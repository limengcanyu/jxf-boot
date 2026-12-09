package org.asura.shardingsphere.infrastructure.persistence.converter;

import org.asura.shardingsphere.domain.OrderItem;
import org.asura.shardingsphere.infrastructure.persistence.entity.OrderItemEntity;

/**
 * 订单项互转。
 */
public final class OrderItemConverter {

    private OrderItemConverter() {
    }

    public static OrderItem toDomain(OrderItemEntity entity) {
        if (entity == null) {
            return null;
        }
        return new OrderItem(entity.getOrderItemId(), entity.getOrderId(), entity.getUserId(),
                entity.getProductName(), entity.getQuantity());
    }

    public static OrderItemEntity toEntity(OrderItem item) {
        OrderItemEntity entity = new OrderItemEntity();
        entity.setOrderItemId(item.id());
        entity.setOrderId(item.orderId());
        entity.setUserId(item.userId());
        entity.setProductName(item.productName());
        entity.setQuantity(item.quantity());
        return entity;
    }
}
