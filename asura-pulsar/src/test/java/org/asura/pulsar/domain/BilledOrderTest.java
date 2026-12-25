package org.asura.pulsar.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.asura.pulsar.exception.OrderEventRejectedException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 事件折叠规则：金额只在下单时确认，状态只能往前走，重复序号不改变状态。
 */
class BilledOrderTest {

    private static OrderEvent event(int sequence, OrderEventType type, String amount) {
        return new OrderEvent("A1", sequence, type, amount == null ? null : new BigDecimal(amount), 1_700_000_000_000L);
    }

    @Test
    @DisplayName("CREATED 写入订单总额，PAID 只推进状态不重复计金额")
    void shouldCountAmountOnlyOnce() {
        BilledOrder created = BilledOrder.initial("A1").apply(event(1, OrderEventType.CREATED, "99.50"));
        assertThat(created.totalAmount()).isEqualByComparingTo("99.50");
        assertThat(created.status()).isEqualTo(OrderStatus.CREATED);

        BilledOrder paid = created.apply(event(2, OrderEventType.PAID, "99.50"));
        assertThat(paid.totalAmount()).isEqualByComparingTo("99.50");
        assertThat(paid.status()).isEqualTo(OrderStatus.PAID);
    }

    @Test
    @DisplayName("完整状态机 CREATED → PAID → SHIPPED")
    void shouldWalkThroughStateMachine() {
        BilledOrder order = BilledOrder.initial("A1")
                .apply(event(1, OrderEventType.CREATED, "10.00"))
                .apply(event(2, OrderEventType.PAID, "10.00"))
                .apply(event(3, OrderEventType.SHIPPED, null));

        assertThat(order.status()).isEqualTo(OrderStatus.SHIPPED);
        assertThat(order.lastSequence()).isEqualTo(3);
    }

    @Test
    @DisplayName("序号不大于已处理序号时返回自身，表示重复或迟到")
    void shouldIgnoreStaleSequence() {
        BilledOrder order = BilledOrder.initial("A1").apply(event(2, OrderEventType.CREATED, "10.00"));

        assertThat(order.apply(event(2, OrderEventType.CREATED, "10.00"))).isSameAs(order);
        assertThat(order.apply(event(1, OrderEventType.CREATED, "10.00"))).isSameAs(order);
    }

    @Test
    @DisplayName("跳过状态直接 SHIPPED 抛异常")
    void shouldRejectSkipState() {
        assertThatThrownBy(() -> BilledOrder.initial("A1").apply(event(1, OrderEventType.SHIPPED, null)))
                .isInstanceOf(OrderEventRejectedException.class)
                .hasMessageContaining("SHIPPED");
    }

    @Test
    @DisplayName("已取消的订单不接受 PAID")
    void shouldRejectPaidAfterCancelled() {
        BilledOrder cancelled = BilledOrder.initial("A1")
                .apply(event(1, OrderEventType.CREATED, "10.00"))
                .apply(event(2, OrderEventType.CANCELLED, "10.00"));

        assertThatThrownBy(() -> cancelled.apply(event(3, OrderEventType.PAID, "10.00")))
                .isInstanceOf(OrderEventRejectedException.class)
                .hasMessageContaining("CANCELLED");
    }

    @Test
    @DisplayName("需要金额的事件金额为空或非正数时抛异常")
    void shouldRejectInvalidAmount() {
        assertThatThrownBy(() -> BilledOrder.initial("A1").apply(event(1, OrderEventType.CREATED, null)))
                .isInstanceOf(OrderEventRejectedException.class)
                .hasMessageContaining("金额");

        assertThatThrownBy(() -> BilledOrder.initial("A1").apply(event(1, OrderEventType.CREATED, "-1.00")))
                .isInstanceOf(OrderEventRejectedException.class)
                .hasMessageContaining("金额");

        // 0 元是闭区间的端点：>= 0 放行的话，订单会带着 0 元总额进账，
        // 记账侧对账时"有单无金额"，比直接拒收难查得多
        assertThatThrownBy(() -> BilledOrder.initial("A1").apply(event(1, OrderEventType.CREATED, "0.00")))
                .isInstanceOf(OrderEventRejectedException.class)
                .hasMessageContaining("金额")
                .hasMessageContaining("0.00");
    }

    @Test
    @DisplayName("已发货的订单不能再取消")
    void shouldRejectCancelAfterShipped() {
        BilledOrder shipped = BilledOrder.initial("A1")
                .apply(event(1, OrderEventType.CREATED, "10.00"))
                .apply(event(2, OrderEventType.PAID, "10.00"))
                .apply(event(3, OrderEventType.SHIPPED, null));

        assertThatThrownBy(() -> shipped.apply(event(4, OrderEventType.CANCELLED, "10.00")))
                .isInstanceOf(OrderEventRejectedException.class);
    }

    @Test
    @DisplayName("已下单的订单不接受第二个 CREATED：金额只能确定一次")
    void shouldRejectSecondCreated() {
        BilledOrder created = BilledOrder.initial("A1").apply(event(1, OrderEventType.CREATED, "10.00"));

        assertThatThrownBy(() -> created.apply(event(2, OrderEventType.CREATED, "10.00")))
                .isInstanceOf(OrderEventRejectedException.class)
                .hasMessageContaining("CREATED");
    }

    @Test
    @DisplayName("还没下单就支付：报当前状态 NEW，而不是静默接受")
    void shouldRejectPaidBeforeCreated() {
        assertThatThrownBy(() -> BilledOrder.initial("A1").apply(event(1, OrderEventType.PAID, "10.00")))
                .isInstanceOf(OrderEventRejectedException.class)
                .hasMessageContaining("NEW");
    }

    @Test
    @DisplayName("重复支付被拒绝：PAID 只接受一次")
    void shouldRejectDoublePaid() {
        BilledOrder paid = BilledOrder.initial("A1")
                .apply(event(1, OrderEventType.CREATED, "10.00"))
                .apply(event(2, OrderEventType.PAID, "10.00"));

        assertThatThrownBy(() -> paid.apply(event(3, OrderEventType.PAID, "10.00")))
                .isInstanceOf(OrderEventRejectedException.class)
                .hasMessageContaining("PAID");
    }

    @Test
    @DisplayName("只下单就发货：必须经过支付")
    void shouldRejectShippedBeforePaid() {
        BilledOrder created = BilledOrder.initial("A1").apply(event(1, OrderEventType.CREATED, "10.00"));

        assertThatThrownBy(() -> created.apply(event(2, OrderEventType.SHIPPED, null)))
                .isInstanceOf(OrderEventRejectedException.class)
                .hasMessageContaining("CREATED");
    }

    @Test
    @DisplayName("未下单直接取消是允许的，状态终结为 CANCELLED")
    void shouldAllowCancelBeforeCreated() {
        BilledOrder cancelled = BilledOrder.initial("A1").apply(event(1, OrderEventType.CANCELLED, "10.00"));

        assertThat(cancelled.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(cancelled.lastSequence()).isEqualTo(1);
        assertThat(cancelled.totalAmount()).as("没下过单，不该凭空出现金额").isEqualByComparingTo("0");
    }
}
