package org.asura.rabbitmq.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 领域对象：状态流转、消息体的字段裁剪。
 */
class DomainModelTest {

    private static final Order ORDER =
            new Order("o-1", "机械键盘", 2, new BigDecimal("399.00"), OrderStatus.CREATED);

    @Test
    @DisplayName("withStatus 只换状态，其它字段原样保留（record 的不可变更新）")
    void withStatusKeepsOtherFields() {
        Order paid = ORDER.withStatus(OrderStatus.STOCK_CONFIRMED);

        assertThat(paid).isNotSameAs(ORDER);
        assertThat(paid.status()).isEqualTo(OrderStatus.STOCK_CONFIRMED);
        assertThat(paid.id()).isEqualTo(ORDER.id());
        assertThat(paid.itemName()).isEqualTo(ORDER.itemName());
        assertThat(paid.quantity()).isEqualTo(ORDER.quantity());
        assertThat(paid.amount()).isEqualTo(ORDER.amount());
        assertThat(ORDER.status()).as("原对象不被改动").isEqualTo(OrderStatus.CREATED);
    }

    @Test
    @DisplayName("订单状态三个取值覆盖\"创建 → 库存成功/失败\"两条出口")
    void orderStatusValues() {
        assertThat(OrderStatus.values()).containsExactly(
                OrderStatus.CREATED, OrderStatus.STOCK_CONFIRMED, OrderStatus.STOCK_FAILED);
    }

    @Test
    @DisplayName("消息体按值比较，发出去什么就能断言什么")
    void messageRecordsCompareByValue() {
        assertThat(new OrderMessage("o-1", "键盘", 1, BigDecimal.ONE))
                .isEqualTo(new OrderMessage("o-1", "键盘", 1, BigDecimal.ONE));
        assertThat(new StockResult("o-1", true, "ok"))
                .isEqualTo(new StockResult("o-1", true, "ok"))
                .isNotEqualTo(new StockResult("o-1", false, "ok"));
    }
}