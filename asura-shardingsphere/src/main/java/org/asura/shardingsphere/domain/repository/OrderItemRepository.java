package org.asura.shardingsphere.domain.repository;

import java.util.List;

import org.asura.shardingsphere.domain.OrderItem;

/**
 * 订单项仓储。
 */
public interface OrderItemRepository {

    OrderItem save(OrderItem item);

    List<OrderItem> findByOrderId(Long orderId);

    long count();
}
