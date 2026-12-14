package org.asura.ddd.structure.order.infrastructure.persistence;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** 订单行映射对象。 */
class OrderItemEntityTest {

    @Test
    void accessorsRoundTripEveryColumn() {
        OrderItemEntity entity = new OrderItemEntity();

        entity.setId("l1");
        entity.setOrderId("o1");
        entity.setProductId("p1");
        entity.setProductName("机械键盘");
        entity.setUnitPrice(new BigDecimal("399.00"));
        entity.setQuantity(2);

        assertThat(entity.getId()).isEqualTo("l1");
        assertThat(entity.getOrderId()).isEqualTo("o1");
        assertThat(entity.getProductId()).isEqualTo("p1");
        assertThat(entity.getProductName()).isEqualTo("机械键盘");
        assertThat(entity.getUnitPrice()).isEqualByComparingTo("399.00");
        assertThat(entity.getQuantity()).isEqualTo(2);
    }
}