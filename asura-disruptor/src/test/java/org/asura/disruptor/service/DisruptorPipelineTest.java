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