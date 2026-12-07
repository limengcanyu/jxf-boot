package org.asura.disruptor.service;

import com.lmax.disruptor.SleepingWaitStrategy;
import com.lmax.disruptor.dsl.Disruptor;
import com.lmax.disruptor.dsl.ProducerType;
import org.asura.disruptor.event.MessageEvent;
import org.asura.disruptor.event.MessageEventFactory;
import org.asura.disruptor.handler.LoggingExceptionHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;

/**
 * 端到端的环上行为：发得出、消费得到、顺序不乱、满了会拒绝。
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
        assertThat(consumed).containsExactlyElementsOf(java.util.stream.LongStream.rangeClosed(1, 50).boxed().toList());
    }

    @Test
    @DisplayName("环满时抛 RejectedExecutionException，而不是把请求线程卡住")
    void rejectsWhenFull() throws InterruptedException {
        CountDownLatch gate = new CountDownLatch(1);
        disruptor = createDisruptor(4, (event, sequence, endOfBatch) -> {
            try {
                gate.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        MessagePublisher publisher = new MessagePublisher(disruptor.getRingBuffer());

        for (int i = 0; i < 4; i++) {
            publisher.publish("order", "payload-" + i);
        }

        assertThatThrownBy(() -> publisher.publish("order", "overflow"))
                .isInstanceOf(RejectedExecutionException.class)
                .hasMessageContaining("缓冲区已满");

        gate.countDown();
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
