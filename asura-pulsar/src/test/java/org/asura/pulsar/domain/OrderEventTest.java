package org.asura.pulsar.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.asura.pulsar.exception.OrderEventRejectedException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 事件结构校验：坏消息在反序列化阶段就该被拦下，而不是让下游去猜。
 */
class OrderEventTest {

    @Test
    @DisplayName("结构完整的事件可以构造")
    void shouldAcceptValidEvent() {
        OrderEvent event = OrderEvent.of("A1", 1, OrderEventType.CREATED, new BigDecimal("9.90"));

        assertThat(event.orderId()).isEqualTo("A1");
        assertThat(event.occurredAtEpochMilli()).isPositive();
    }

    @Test
    @DisplayName("orderId 为空直接拒绝")
    void shouldRejectBlankOrderId() {
        assertThatThrownBy(() -> OrderEvent.of("  ", 1, OrderEventType.CREATED, BigDecimal.ONE))
                .isInstanceOf(OrderEventRejectedException.class)
                .hasMessageContaining("orderId");
    }

    /**
     * 空白串与 null 走的是两条短路分支：只测空白串，"null 也要拦"这半边永远没人走过。
     * 上游（别的系统）发来的 JSON 少一个字段，落在这里就是 null。
     */
    @Test
    @DisplayName("orderId 为 null 也拒绝：别的系统少发字段时是 null，不是空白串")
    void shouldRejectNullOrderId() {
        assertThatThrownBy(() -> OrderEvent.of(null, 1, OrderEventType.CREATED, BigDecimal.ONE))
                .isInstanceOf(OrderEventRejectedException.class)
                .hasMessageContaining("orderId");
    }

    @Test
    @DisplayName("序号必须从 1 开始")
    void shouldRejectNonPositiveSequence() {
        assertThatThrownBy(() -> OrderEvent.of("A1", 0, OrderEventType.CREATED, BigDecimal.ONE))
                .isInstanceOf(OrderEventRejectedException.class)
                .hasMessageContaining("sequence");
    }

    @Test
    @DisplayName("类型为空直接拒绝")
    void shouldRejectNullType() {
        assertThatThrownBy(() -> new OrderEvent("A1", 1, null, BigDecimal.ONE, 1_700_000_000_000L))
                .isInstanceOf(OrderEventRejectedException.class)
                .hasMessageContaining("type");
    }

    @Test
    @DisplayName("时间戳必须为正")
    void shouldRejectNonPositiveTimestamp() {
        assertThatThrownBy(() -> new OrderEvent("A1", 1, OrderEventType.CREATED, BigDecimal.ONE, 0L))
                .isInstanceOf(OrderEventRejectedException.class)
                .hasMessageContaining("occurredAtEpochMilli");
    }

    @Test
    @DisplayName("金额校验不在结构层——负数金额要留给消费端拒收，才能验证重试与死信")
    void shouldAllowIllegalAmountAtStructureLevel() {
        OrderEvent event = new OrderEvent("A1", 1, OrderEventType.CREATED, new BigDecimal("-1.00"), 1_700_000_000_000L);

        assertThat(event.amount()).isNegative();
    }
}