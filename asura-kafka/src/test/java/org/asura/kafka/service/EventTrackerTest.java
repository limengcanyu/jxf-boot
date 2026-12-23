package org.asura.kafka.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.asura.kafka.domain.OrderEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 内存记录表。
 *
 * <p>它同时是测试断言的依据，所以"按 orderId 去重"和 {@code clear()} 的行为必须稳定：
 * 去重一旦失效，重复投递会被算成两条；{@code clear()} 只清一半，会让下一条用例看到上一条的残留。</p>
 */
class EventTrackerTest {

    private final EventTracker tracker = new EventTracker();

    private static OrderEvent event(String orderId) {
        return new OrderEvent(orderId, "机械键盘", 2, new BigDecimal("599.00"));
    }

    @Test
    @DisplayName("已处理事件按 orderId 去重，后到的覆盖先到的")
    void processedDeduplicatesByOrderId() {
        tracker.recordProcessed(event("order-1"));
        tracker.recordProcessed(new OrderEvent("order-1", "机械键盘", 5, new BigDecimal("1499.00")));
        tracker.recordProcessed(event("order-2"));

        assertThat(tracker.processed()).hasSize(2);
        assertThat(tracker.processed())
                .filteredOn(item -> "order-1".equals(item.orderId()))
                .singleElement()
                .extracting(OrderEvent::quantity)
                .isEqualTo(5);
    }

    @Test
    @DisplayName("死信按发生顺序全量保留，不去重（同一条消息可以多次失败）")
    void deadLettersKeepEveryEntry() {
        tracker.recordDeadLetter("order-bad", "{\"orderId\":\"order-bad\"}", "订单数量非法");
        tracker.recordDeadLetter("order-bad", "{\"orderId\":\"order-bad\"}", "订单数量非法");

        assertThat(tracker.deadLetters()).hasSize(2)
                .allSatisfy(dead -> {
                    assertThat(dead.orderId()).isEqualTo("order-bad");
                    assertThat(dead.payload()).contains("order-bad");
                    assertThat(dead.reason()).isEqualTo("订单数量非法");
                });
    }

    @Test
    @DisplayName("clear 把两个列表都清空")
    void clearRemovesProcessedAndDeadLetters() {
        tracker.recordProcessed(event("order-1"));
        tracker.recordDeadLetter("order-2", "{}", "boom");

        tracker.clear();

        assertThat(tracker.processed()).isEmpty();
        assertThat(tracker.deadLetters()).isEmpty();
    }

    @Test
    @DisplayName("读出来的是快照，改不动内部状态")
    void returnsImmutableSnapshots() {
        tracker.recordProcessed(event("order-1"));

        assertThatThrownBy(() -> tracker.processed().add(event("order-2")))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> tracker.deadLetters().add(new EventTracker.DeadLetter("order-2", "{}", "boom")))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("空表读出空列表而不是 null")
    void emptyTrackerReturnsEmptyLists() {
        assertThat(tracker.processed()).isEmpty();
        assertThat(tracker.deadLetters()).isEmpty();
    }
}