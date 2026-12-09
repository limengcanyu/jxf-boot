package org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.order.converter;

import java.util.List;

import org.asura.mybatisplus.druid.multi.datasource.domain.Order;
import org.asura.mybatisplus.druid.multi.datasource.domain.OrderItem;
import org.asura.mybatisplus.druid.multi.datasource.domain.OrderStatus;
import org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.order.entity.OrderEntity;
import org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.order.entity.OrderItemEntity;
import org.springframework.stereotype.Component;

@Component
public class OrderConverter {

    public Order toDomain(OrderEntity entity, List<OrderItem> items) {
        return new Order(entity.getId(), entity.getOrderNo(), entity.getUserId(), entity.getCompanyId(),
                entity.getAmount(), OrderStatus.valueOf(entity.getStatus()), items,
                entity.getCreatedAt(), entity.getVersion());
    }

    public OrderEntity toEntity(Order order) {
        OrderEntity entity = new OrderEntity();
        entity.setId(order.id());
        entity.setOrderNo(order.orderNo());
        entity.setUserId(order.userId());
        entity.setCompanyId(order.companyId());
        entity.setAmount(order.amount());
        entity.setStatus(order.status().name());
        entity.setCreatedAt(order.createdAt());
        // 新建订单显式给 0：DB 的 default 只在 SQL 不含该列时生效，而 MP 会把 null 也排除掉
        entity.setVersion(order.version() == null ? 0 : order.version());
        return entity;
    }

    public OrderItemEntity toItemEntity(Long orderId, OrderItem item) {
        OrderItemEntity entity = new OrderItemEntity();
        entity.setOrderId(orderId);
        entity.setProductName(item.productName());
        entity.setQuantity(item.quantity());
        entity.setPrice(item.price());
        return entity;
    }

    public OrderItem toItemDomain(OrderItemEntity entity) {
        return new OrderItem(entity.getProductName(), entity.getQuantity(), entity.getPrice());
    }
}
