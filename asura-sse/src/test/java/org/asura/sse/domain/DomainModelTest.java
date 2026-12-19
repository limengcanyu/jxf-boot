package org.asura.sse.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 领域对象：订单状态机与事件载体。
 */
class DomainModelTest {

    @Test
    @DisplayName("订单状态按业务流转顺序声明，前端下拉框直接用它")
    void orderStatusFollowsBusinessFlow() {
        assertThat(OrderStatus.values())
                .containsExactly(OrderStatus.CREATED, OrderStatus.PAID, OrderStatus.SHIPPED,
                        OrderStatus.DELIVERED, OrderStatus.CANCELLED);
    }

    @Test
    @DisplayName("事件对象按值比较，便于测试与幂等判断")
    void recordsCompareByValue() {
        Instant now = Instant.parse("2026-12-13T08:00:00Z");

        assertThat(new OrderStatusEvent("ORD-1", "PAID", null, now))
                .isEqualTo(new OrderStatusEvent("ORD-1", "PAID", null, now));

        SseEvent event = new SseEvent(3L, "orders", "order-status", "payload", now);
        assertThat(event.id()).isEqualTo(3L);
        assertThat(event.channel()).isEqualTo("orders");
        assertThat(event.type()).isEqualTo("order-status");
        assertThat(event.payload()).isEqualTo("payload");
        assertThat(event.createdAt()).isEqualTo(now);
    }

    @Test
    @DisplayName("全局事件的 channel 可以为 null，这是\"发给所有人\"的表示")
    void globalEventHasNullChannel() {
        SseEvent event = new SseEvent(1L, null, "broadcast", "x", Instant.now());

        assertThat(event.channel()).isNull();
    }
}