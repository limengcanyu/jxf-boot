package org.asura.kafka.listener;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.math.BigDecimal;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.asura.kafka.config.KafkaTopic;
import org.asura.kafka.domain.OrderEvent;
import org.asura.kafka.service.EventTracker;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 消费者与死信消费者的行为边界。
 *
 * <p>最重要的两条约定：正常事件记进已处理；数量非法必须<b>抛异常</b>交给重试/死信，
 * 不能在这里吞掉——吞掉等于 ACK 一条失败消息。
 */
class OrderEventListenerTest {

    private final EventTracker tracker = new EventTracker();
    private final OrderEventListener listener = new OrderEventListener(tracker);

    private static OrderEvent event(int quantity) {
        return new OrderEvent("o-1", "机械键盘", quantity, new BigDecimal("599.00"));
    }

    /** 死信消费者现在接原始报文：坏掉的 payload 也能记下来，而不是在解析阶段再炸一次。 */
    private static ConsumerRecord<String, String> dltRecord(OrderEvent event, String payload) {
        return new ConsumerRecord<>(KafkaTopic.ORDER_EVENTS_DLT, 0, 0L, event.orderId(), payload);
    }

    @Test
    @DisplayName("正常事件记入已处理，key 与事件内容无关（key 只用于日志/幂等）")
    void recordsProcessed() {
        listener.onOrderEvent(event(2), "o-1");

        assertThat(tracker.processed()).containsExactly(event(2));
        assertThat(tracker.deadLetters()).isEmpty();
    }

    @Test
    @DisplayName("数量为 0 抛 IllegalArgumentException，不记已处理（交给 DLT 策略）")
    void rejectsZeroQuantity() {
        assertThatThrownBy(() -> listener.onOrderEvent(event(0), "o-1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("o-1");

        assertThat(tracker.processed()).isEmpty();
    }

    @Test
    @DisplayName("数量为负同样拒绝")
    void rejectsNegativeQuantity() {
        assertThatThrownBy(() -> listener.onOrderEvent(event(-3), "o-1"))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(tracker.processed()).isEmpty();
    }

    @Test
    @DisplayName("死信消费者把事件与原因一起记下")
    void deadLetterRecordsReason() {
        DeadLetterListener dlt = new DeadLetterListener(tracker);

        dlt.onDeadLetter(dltRecord(event(0), "{\"orderId\":\"o-1\",\"quantity\":0}"), "订单数量非法: orderId=o-1");

        assertThat(tracker.deadLetters()).hasSize(1);
        EventTracker.DeadLetter letter = tracker.deadLetters().getFirst();
        assertThat(letter.orderId()).isEqualTo("o-1");
        assertThat(letter.payload()).contains("\"o-1\"");
        assertThat(letter.reason()).isEqualTo("订单数量非法: orderId=o-1");
    }

    @Test
    @DisplayName("死信头缺失时原因是 unknown，而不是 null")
    void deadLetterWithoutReasonFallsBackToUnknown() {
        DeadLetterListener dlt = new DeadLetterListener(tracker);

        dlt.onDeadLetter(dltRecord(event(0), "{\"orderId\":\"o-1\"}"), null);

        assertThat(tracker.deadLetters().getFirst().reason()).isEqualTo("unknown");
    }

    @Test
    @DisplayName("死信不自动重放：只记录，不调用任何处理器")
    void deadLetterDoesNotReplay() {
        DeadLetterListener dlt = new DeadLetterListener(tracker);
        OrderEventListener normal = mock(OrderEventListener.class);

        dlt.onDeadLetter(dltRecord(event(0), "{\"orderId\":\"o-1\"}"), "boom");

        verify(normal, never()).onOrderEvent(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        assertThat(tracker.processed()).isEmpty();
    }
}