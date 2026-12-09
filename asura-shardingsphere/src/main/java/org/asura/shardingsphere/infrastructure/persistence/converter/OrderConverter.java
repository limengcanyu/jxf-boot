package org.asura.shardingsphere.infrastructure.persistence.converter;

import org.asura.shardingsphere.domain.Order;
import org.asura.shardingsphere.domain.OrderStatus;
import org.asura.shardingsphere.infrastructure.persistence.entity.OrderEntity;

/**
 * 订单领域对象与持久化对象互转。
 */
public final class OrderConverter {

    private OrderConverter() {
    }

    public static Order toDomain(OrderEntity entity) {
        if (entity == null) {
            return null;
        }
        return new Order(entity.getOrderId(), entity.getUserId(), entity.getOrderNo(), entity.getAmount(),
                OrderStatus.valueOf(entity.getStatus()), entity.getCreatedAt());
    }

    public static OrderEntity toEntity(Order order) {
        OrderEntity entity = new OrderEntity();
        entity.setOrderId(order.id());
        entity.setUserId(order.userId());
        entity.setOrderNo(order.orderNo());
        entity.setAmount(order.amount());
        entity.setStatus(order.status().name());
        entity.setCreatedAt(order.createdAt());
        return entity;
    }
}
