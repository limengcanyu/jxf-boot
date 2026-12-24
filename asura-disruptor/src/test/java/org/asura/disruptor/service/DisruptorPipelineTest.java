package org.asura.disruptor.service;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.function.BooleanSupplier;

import com.lmax.disruptor.SleepingWaitStrategy;
import com.lmax.disruptor.dsl.Disruptor;
import com.lmax.disruptor.dsl.ProducerType;
import org.asura.disruptor.event.MessageEvent;
import org.asura.disruptor.event.MessageEventFactory;
import org.asura.disruptor.exception.BufferFullException;
import org.asura.disruptor.handler.LoggingExceptionHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;

/**
 * 端到端的环上行为：发得出、消费得到、顺序不乱、满了会拒绝。
 *
 * <p>这些用例自己起 Disruptor 线程，不依赖 Spring 上下文，所以是纯单元测试而不是 {@code *IT}。
 */
@Timeout(10)
class DisruptorPipelineTest {

    private Disruptor<MessageEvent> disruptor;

    @AfterEach
    void tearDown() {
        if (disruptor != null) {
            disruptor.shutdown();
        }
    }

    @Test
    @DisplayName("发布 50 条消息，按发布顺序全部被消费")
    void publishesAndConsumesInOrder() throws InterruptedException {
        List<Long> consumed = new CopyOnWriteArrayList<>();
        disruptor = createDisruptor(64, (event, sequence, endOfBatch) -> consumed.add(event.getId()));
        MessagePublisher publisher = new MessagePublisher(disruptor.getRingBuffer());

        for (int i = 0; i < 50; i++) {
            publisher.publish("order", "payload-" + i);
        }

        await(() -> consumed.size() == 50);
        assertThat(consumed)
                .containsExactlyElementsOf(java.util.stream.LongStream.rangeClosed(1, 50).boxed().toList());
    }

    @Test
    @DisplayName("入环的事件要带齐 type / payload / receivedAt：漏一个，消费端拿到的就是上一条的残留值")
    void publishFillsEveryEventField() throws InterruptedException {
        List<String> seen = new CopyOnWriteArrayList<>();
        disruptor = createDisruptor(16, (event, sequence, endOfBatch) ->
                seen.add(event.getType() + "|" + event.getPayload() + "|" + event.getReceivedAt()));
        MessagePublisher publisher = new MessagePublisher(disruptor.getRingBuffer());
        long before = System.currentTimeMillis();

        long id = publisher.publish("order", "payload-1");

        await(() -> seen.size() == 1);
        String[] parts = seen.getFirst().split("\\|", 3);
        assertThat(parts[0]).isEqualTo("order");
        assertThat(parts[1]).isEqualTo("payload-1");
        long receivedAt = Long.parseLong(parts[2]);
        assertThat(receivedAt).isBetween(before, System.currentTimeMillis());
        assertThat(id).isPositive();
    }

    @Test
    @DisplayName("环满后发布被拒绝，而不是把请求线程卡住")
    void rejectsWhenFull() {
        CountDownLatch gate = new CountDownLatch(1);
        disruptor = createDisruptor(4, (event, sequence, endOfBatch) -> {
            try {
                gate.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        MessagePublisher publisher = new MessagePublisher(disruptor.getRingBuffer());

        int sent = 0;
        boolean rejected = false;
        // 一直发到被拒为止，不对"第几条被拒"做假设：消费者可能在两次 publish 之间取走第一条、
        // 让一个槽提前释放。原实现写死"第 5 条必被拒"，在慢机器上会偶发失败。
        for (int i = 0; i < 64 && !rejected; i++) {
            try {
                publisher.publish("order", "payload-" + i);
                sent++;
            } catch (BufferFullException e) {
                rejected = true;
                assertThat(e.getMessage()).contains("缓冲区已满");
            }
        }
        gate.countDown();

        assertThat(rejected).as("环只有 4 个槽，一直发下去必须被拒").isTrue();
        assertThat(sent).as("被拒之前最多写满 4 个槽").isLessThanOrEqualTo(4);
    }

    @Test
    @DisplayName("环满被拒的那一次不消耗 id：下一条成功的消息 id 紧接上一条")
    void rejectedPublishDoesNotBurnId() throws InterruptedException {
        CountDownLatch gate = new CountDownLatch(1);
        disruptor = createDisruptor(4, (event, sequence, endOfBatch) -> {
            try {
                gate.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        MessagePublisher publisher = new MessagePublisher(disruptor.getRingBuffer());

        long lastAccepted = 0;
        boolean rejected = false;
        for (int i = 0; i < 64 && !rejected; i++) {
            try {
                lastAccepted = publisher.publish("order", "payload-" + i);
            } catch (BufferFullException e) {
                rejected = true;
            }
        }
        assertThat(rejected).as("环只有 4 个槽，一直发下去必须被拒").isTrue();

        // 放行消费者，等环重新腾出槽位
        gate.countDown();
        await(() -> publisher.remainingCapacity() > 0);

        // 被拒的那次如果把 id 用掉了，这里会拿到 lastAccepted + 2，日志里像是丢了一条
        assertThat(publisher.publish("order", "after-reject")).isEqualTo(lastAccepted + 1);
    }

    @Test
    @DisplayName("消费端抛异常不会让链路停掉，后续消息继续被处理")
    void consumerExceptionDoesNotStopPipeline() throws InterruptedException {
        List<Long> consumed = new CopyOnWriteArrayList<>();
        disruptor = createDisruptor(64, (event, sequence, endOfBatch) -> {
            consumed.add(event.getId());
            if (event.getId() == 3) {
                throw new IllegalStateException("演示用：第 3 条消费失败");
            }
        });
        MessagePublisher publisher = new MessagePublisher(disruptor.getRingBuffer());

        for (int i = 1; i <= 6; i++) {
            publisher.publish("order", "payload-" + i);
        }

        // 第 3 条抛异常后，4/5/6 仍然要被消费；用的是 LoggingExceptionHandler 而不是默认的
        // FatalExceptionHandler（后者会让该消费者线程直接退出，之后消息全堆积）
        await(() -> consumed.size() == 6);
        assertThat(consumed).containsExactly(1L, 2L, 3L, 4L, 5L, 6L);
    }

    @Test
    @DisplayName("超长 payload 被拒在环外：容量不变、不消耗 id")
    void rejectsOversizedPayloadBeforeTouchingRing() throws InterruptedException {
        List<Long> consumed = new CopyOnWriteArrayList<>();
        // 卡住消费：不卡的化第一条会被异步取走，remainingCapacity 会自己回升，
        // 断言"容量没变"就变成跟消费者赛跑
        CountDownLatch gate = new CountDownLatch(1);
        disruptor = createDisruptor(8, (event, sequence, endOfBatch) -> {
            try {
                gate.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            consumed.add(event.getId());
        });
        MessagePublisher publisher = new MessagePublisher(disruptor.getRingBuffer());

        long firstId = publisher.publish("order", "ok");
        long capacityAfterFirst = publisher.remainingCapacity();
        assertThat(capacityAfterFirst).isEqualTo(7);

        String giant = "x".repeat(MessagePublisher.MAX_PAYLOAD_LENGTH + 1);
        assertThatThrownBy(() -> publisher.publish("order", giant))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("payload 过长")
                .hasMessageContaining(String.valueOf(MessagePublisher.MAX_PAYLOAD_LENGTH));

        // 被拒的请求既没占槽（容量不变），也没浪费一个 id：下一条仍是 2 而不是 3。
        // 原来校验放在 incrementAndGet() 之后，id 会跳号，排查日志时像是"丢了一条消息"
        assertThat(publisher.remainingCapacity()).isEqualTo(capacityAfterFirst);
        assertThat(publisher.publish("order", "ok")).isEqualTo(firstId + 1);
        gate.countDown();

        await(() -> consumed.size() == 2);
        assertThat(consumed).containsExactly(firstId, firstId + 1);
    }

    @Test
    @DisplayName("payload 恰好 64KB 通过，type 恰好 64 字符通过")
    void acceptsBoundaryLengths() {
        disruptor = createDisruptor(8, (event, sequence, endOfBatch) -> {
        });
        MessagePublisher publisher = new MessagePublisher(disruptor.getRingBuffer());

        assertThat(publisher.publish("t".repeat(MessagePublisher.MAX_TYPE_LENGTH),
                "x".repeat(MessagePublisher.MAX_PAYLOAD_LENGTH))).isPositive();
        assertThat(publisher.publish("order", null)).isPositive();
    }

    @Test
    @DisplayName("超长 type 与空 type 都在环外被拒")
    void rejectsBadTypeBeforeTouchingRing() {
        disruptor = createDisruptor(8, (event, sequence, endOfBatch) -> {
        });
        MessagePublisher publisher = new MessagePublisher(disruptor.getRingBuffer());
        long capacity = publisher.remainingCapacity();

        assertThatThrownBy(() -> publisher.publish("t".repeat(MessagePublisher.MAX_TYPE_LENGTH + 1), "p"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("type 过长");
        assertThatThrownBy(() -> publisher.publish(null, "p"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("type 不能为空");
        assertThatThrownBy(() -> publisher.publish("  ", "p"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("type 不能为空");

        assertThat(publisher.remainingCapacity()).isEqualTo(capacity);
    }

    private Disruptor<MessageEvent> createDisruptor(int bufferSize,
                                                    com.lmax.disruptor.EventHandler<MessageEvent> handler) {
        Disruptor<MessageEvent> created = new Disruptor<>(
                new MessageEventFactory(),
                bufferSize,
                runnable -> new Thread(runnable, "test-disruptor"),
                ProducerType.MULTI,
                new SleepingWaitStrategy());
        created.setDefaultExceptionHandler(new LoggingExceptionHandler());
        created.handleEventsWith(handler);
        created.start();
        return created;
    }

    private void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 3_000;
        while (!condition.getAsBoolean()) {
            if (System.currentTimeMillis() > deadline) {
                fail("等待消费超时");
            }
            Thread.sleep(5);
        }
    }
}