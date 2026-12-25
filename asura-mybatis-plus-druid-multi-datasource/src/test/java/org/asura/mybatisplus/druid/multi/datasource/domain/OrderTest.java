package org.asura.mybatisplus.druid.multi.datasource.domain;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderTest {

    private static List<OrderItem> items() {
        return List.of(
                new OrderItem("机械键盘", 1, new BigDecimal("199.00")),
                new OrderItem("鼠标垫", 2, new BigDecimal("30.00")));
    }

    @Test
    void createComputesAmountFromItems() {
        Order order = Order.create("SO-1", 1L, 2L, items());

        assertThat(order.amount()).isEqualByComparingTo("259.00");
        assertThat(order.status()).isEqualTo(OrderStatus.CREATED);
        assertThat(order.items()).hasSize(2);
        assertThat(order.version()).isNull();
    }

    @Test
    void rejectsAmountThatDoesNotMatchItems() {
        assertThatThrownBy(() -> new Order(1L, "SO-1", 1L, 2L, new BigDecimal("1.00"),
                OrderStatus.CREATED, items(), null, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("amount");
    }

    @Test
    void rejectsEmptyItems() {
        assertThatThrownBy(() -> Order.create("SO-1", 1L, 2L, List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("订单行");
    }

    @Test
    void rejectsDuplicateProductNameAcrossItems() {
        // 库里 t_order_item 有 uk_t_order_item_order_product，重复会抛 DuplicateKeyException，
        // 而它会被翻译成"订单号已存在"——必须在这里拦成 400，而不是让客户端去改订单号
        List<OrderItem> duplicated = List.of(
                new OrderItem("机械键盘", 1, new BigDecimal("199.00")),
                new OrderItem("机械键盘", 2, new BigDecimal("189.00")));

        assertThatThrownBy(() -> Order.create("SO-1", 1L, 2L, duplicated))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("商品名不能重复")
                .hasMessageContaining("机械键盘");
    }

    @Test
    void cancelMovesToCancelledAndKeepsItems() {
        Order order = new Order(7L, "SO-1", 1L, 2L, null, OrderStatus.CREATED, items(), null, 3);

        Order cancelled = order.cancel();

        assertThat(cancelled.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(cancelled.isCancelled()).isTrue();
        assertThat(cancelled.items()).isEqualTo(order.items());
        assertThat(cancelled.version()).isEqualTo(3);
    }

    @Test
    void cancelIsIdempotent() {
        Order cancelled = new Order(7L, "SO-1", 1L, 2L, null, OrderStatus.CANCELLED, items(), null, 3);

        assertThat(cancelled.cancel()).isSameAs(cancelled);
    }

    @Test
    void rejectsBlankOrderNo() {
        assertThatThrownBy(() -> Order.create(" ", 1L, 2L, items()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("orderNo");
    }

    @Test
    void rejectsNullOrderNoAndNullItems() {
        assertThatThrownBy(() -> Order.create(null, 1L, 2L, items()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("orderNo");

        // null 与空列表是两条分支：只判 isEmpty 会在 null 上 NPE
        assertThatThrownBy(() -> Order.create("SO-1", 1L, 2L, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("订单行");
    }

    @Test
    void rejectsMissingUserOrCompany() {
        assertThatThrownBy(() -> Order.create("SO-1", null, 2L, items()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("userId");
        assertThatThrownBy(() -> Order.create("SO-1", 1L, null, items()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("companyId");
    }

    @Test
    void defaultsStatusToCreatedWhenNull() {
        Order order = new Order(7L, "SO-1", 1L, 2L, null, null, items(), null, 0);

        assertThat(order.status()).isEqualTo(OrderStatus.CREATED);
        assertThat(order.isCancelled()).isFalse();
    }
    @Test
    void rejectsOrderNoLongerThanColumn() {
        // t_order.order_no 是 VARCHAR(64)：不拦就是 MySQL 的 Data too long，最后变成 500
        assertThatThrownBy(() -> Order.create("X".repeat(65), 1L, 2L, items()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("64");
    }

    /** 64 字符与 9999999999.99 金额都是闭区间端点，必须放行。 */
    @Test
    void acceptsTheColumnLimitOfOrderNoAndAmount() {
        Order order = Order.create("X".repeat(64), 1L, 2L,
                List.of(new OrderItem("贵", 1, new BigDecimal("9999999999.99"))));

        assertThat(order.orderNo()).hasSize(64);
        assertThat(order.amount()).isEqualByComparingTo("9999999999.99");
    }

    @Test
    void rejectsAmountBeyondDecimalPrecision() {
        // 单价与数量各自合法，乘起来却超出 DECIMAL(12,2)：改前是 MySQL "Out of range value" → 500
        List<OrderItem> huge = List.of(new OrderItem("贵", 2_000_000_000, new BigDecimal("9999.99")));

        assertThatThrownBy(() -> Order.create("SO-1", 1L, 2L, huge))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("订单金额不能超过");
    }

}
