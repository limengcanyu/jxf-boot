package org.asura.shardingsphere.infrastructure.persistence.converter;

import org.asura.shardingsphere.domain.OrderItem;
import org.asura.shardingsphere.infrastructure.persistence.entity.OrderItemEntity;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OrderItemConverterTest {

    @Test
    void roundTripKeepsEveryField() {
        OrderItem item = new OrderItem(3L, 1L, 2L, "键盘", 4);

        assertThat(OrderItemConverter.toDomain(OrderItemConverter.toEntity(item))).isEqualTo(item);
    }

    @Test
    void nullEntityConvertsToNull() {
        assertThat(OrderItemConverter.toDomain(null)).isNull();
        assertThat(OrderItemConverter.toEntity(OrderItem.create(1L, 2L, "鼠标", 1)).getOrderItemId()).isNull();
    }

    @Test
    void entityWithoutIdStillConverts() {
        OrderItemEntity entity = OrderItemConverter.toEntity(OrderItem.create(1L, 2L, "鼠标", 1));

        assertThat(OrderItemConverter.toDomain(entity).id()).isNull();
    }
}
