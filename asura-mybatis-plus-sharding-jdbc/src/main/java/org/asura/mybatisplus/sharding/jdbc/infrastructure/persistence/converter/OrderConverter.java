package org.asura.mybatisplus.sharding.jdbc.infrastructure.persistence.converter;

import org.asura.mybatisplus.sharding.jdbc.domain.Order;
import org.asura.mybatisplus.sharding.jdbc.domain.OrderStatus;
import org.asura.mybatisplus.sharding.jdbc.infrastructure.persistence.entity.OrderEntity;
import org.springframework.stereotype.Component;

@Component
public class OrderConverter {

    public Order toDomain(OrderEntity entity) {
        return new Order(entity.getId(), entity.getOrderNo(), entity.getUserId(), entity.getAmount(),
                OrderStatus.valueOf(entity.getStatus()), entity.getCreatedAt());
    }

    public OrderEntity toEntity(Order order) {
        OrderEntity entity = new OrderEntity();
        // 新建订单时 id 为 null：MP 不会把 null 字段拼进 INSERT，分片层的雪花算法才有机会生效
        entity.setId(order.id());
        entity.setOrderNo(order.orderNo());
        entity.setUserId(order.userId());
        entity.setAmount(order.amount());
        entity.setStatus(order.status().name());
        entity.setCreatedAt(order.createdAt());
        return entity;
    }
}
