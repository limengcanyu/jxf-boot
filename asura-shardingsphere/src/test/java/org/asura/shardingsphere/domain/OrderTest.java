package org.asura.shardingsphere.domain;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 订单领域不变式：新建即 CREATED、非法入参直接拒绝、取消幂等只对未支付生效。
 */
class OrderTest {

    @Test
    void createStartsInCreatedStatusWithoutId() {
        Order order = Order.create("SO-1", 7L, new BigDecimal("9.90"));

        assertThat(order.id()).isNull();
        assertThat(order.status()).isEqualTo(OrderStatus.CREATED);
        assertThat(order.createdAt()).isNotNull();
        assertThat(order.isCancelled()).isFalse();
    }

    @Test
    void rejectsBlankOrderNo() {
        assertThatThrownBy(() -> Order.create(" ", 1L, BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("订单号");
    }

    @Test
    void rejectsNullFieldsExplicitly() {
        assertThatThrownBy(() -> Order.create(null, 1L, BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("订单号");
        assertThatThrownBy(() -> Order.create("SO-6", null, BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("用户 ID");
        assertThatThrownBy(() -> Order.create("SO-7", 1L, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("金额");
    }

    @Test
    void rejectsNonPositiveUserAndAmount() {
        assertThatThrownBy(() -> Order.create("SO-2", 0L, BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("用户 ID");
        assertThatThrownBy(() -> Order.create("SO-3", 1L, new BigDecimal("-0.01")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("金额");
        // 0.00 也是非正数：signum() == 0 必须一起挡（<= 0 的 <= 侧边界）
        assertThatThrownBy(() -> Order.create("SO-3", 1L, new BigDecimal("0.00")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("金额");
        // 0.01 是最小可接受金额，不会被当成 0 误拒
        assertThat(Order.create("SO-3", 1L, new BigDecimal("0.01")).amount())
                .isEqualByComparingTo("0.01");
    }

    @Test
    void cancelIsIdempotent() {
        Order cancelled = Order.create("SO-4", 1L, BigDecimal.TEN).cancel();

        assertThat(cancelled.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(cancelled.cancel()).isSameAs(cancelled);
        assertThat(OrderStatus.CANCELLED.isFinal()).isTrue();
    }

    @Test
    void paidOrderCannotBeCancelled() {
        Order paid = new Order(1L, 1L, "SO-5", BigDecimal.TEN, OrderStatus.PAID, null);

        assertThatThrownBy(paid::cancel).isInstanceOf(org.asura.shardingsphere.exception.ConflictException.class)
                .hasMessageContaining("已支付订单不能取消");
        assertThat(OrderStatus.PAID.isFinal()).isFalse();
    }

    @Test
    void withIdOnlyReplacesIdentifier() {
        Order order = Order.create("SO-6", 2L, new BigDecimal("3.30"));

        assertThat(order.withId(99L).id()).isEqualTo(99L);
        assertThat(order.withId(99L).orderNo()).isEqualTo("SO-6");
        assertThatCode(() -> order.withId(null)).doesNotThrowAnyException();
    }

    @Test
    void rejectsMissingStatusAndSupportsWithId() {
        assertThatThrownBy(() -> new Order(1L, 1L, "SO-4", BigDecimal.ONE, null,
                java.time.LocalDateTime.of(2026, 1, 1, 0, 0)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("订单状态");

        Order cancelled = new Order(1L, 1L, "SO-4", BigDecimal.ONE, OrderStatus.CANCELLED,
                java.time.LocalDateTime.of(2026, 1, 1, 0, 0));
        assertThat(cancelled.isCancelled()).isTrue();
        assertThat(cancelled.withId(2L).id()).isEqualTo(2L);
    }

    /** 金额上限与列定义 {@code DECIMAL(12,2)} 对齐，领域对象自己也要挡。 */
    @Test
    void rejectsAmountBeyondTheDecimalColumn() {
        assertThatThrownBy(() -> new Order(null, 1L, "SO-9", new BigDecimal("10000000000.00"),
                OrderStatus.CREATED, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("10 位整数");
    }
}
