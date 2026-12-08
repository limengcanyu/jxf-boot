package org.asura.ddd.structure.order.infrastructure.persistence.converter;

import org.asura.ddd.structure.order.domain.model.Order;
import org.asura.ddd.structure.order.domain.model.OrderItem;
import org.asura.ddd.structure.order.domain.model.OrderStatus;
import org.asura.ddd.structure.order.domain.model.ShippingAddress;
import org.asura.ddd.structure.order.infrastructure.persistence.OrderEntity;
import org.asura.ddd.structure.order.infrastructure.persistence.OrderItemEntity;

import java.util.List;

/**
 * 订单与表记录之间的翻译。
 * <p>
 * 订单是"一主多从"的聚合：主表存金额与状态，从表存订单行，读取时必须一起取，
 * 所以转换方法要求调用方把从表记录一起传进来——避免有人只转主表得到一个没有订单行的订单。
 */
public final class OrderConverter {

    private OrderConverter() {
    }

    public static Order toDomain(OrderEntity entity, List<OrderItemEntity> itemEntities) {
        List<OrderItem> items = itemEntities.stream()
                .map(item -> OrderItem.reconstruct(item.getId(), item.getProductId(), item.getProductName(),
                        item.getUnitPrice(), item.getQuantity()))
                .toList();
        ShippingAddress address = new ShippingAddress(entity.getShippingProvince(), entity.getShippingCity(),
                entity.getShippingDistrict(), entity.getShippingDetail(), entity.getShippingZipCode());
        return Order.reconstruct(entity.getId(), entity.getUserId(), address,
                OrderStatus.valueOf(entity.getStatus()), items, entity.getCreatedAt(), entity.getUpdatedAt());
    }

    public static OrderEntity toNewEntity(Order order) {
        OrderEntity entity = new OrderEntity();
        entity.setId(order.id());
        entity.setVersion(1L);
        copy(order, entity);
        return entity;
    }

    public static void copy(Order order, OrderEntity entity) {
        entity.setUserId(order.userId());
        entity.setShippingProvince(order.shippingAddress().province());
        entity.setShippingCity(order.shippingAddress().city());
        entity.setShippingDistrict(order.shippingAddress().district());
        entity.setShippingDetail(order.shippingAddress().detail());
        entity.setShippingZipCode(order.shippingAddress().zipCode());
        entity.setTotalAmount(order.totalAmount());
        entity.setStatus(order.status().name());
        entity.setCreatedAt(order.createdAt());
        entity.setUpdatedAt(order.updatedAt());
    }

    public static OrderItemEntity toItemEntity(String orderId, OrderItem item) {
        OrderItemEntity entity = new OrderItemEntity();
        entity.setId(item.id());
        entity.setOrderId(orderId);
        entity.setProductId(item.productId());
        entity.setProductName(item.productName());
        entity.setUnitPrice(item.unitPrice());
        entity.setQuantity(item.quantity());
        return entity;
    }
}
