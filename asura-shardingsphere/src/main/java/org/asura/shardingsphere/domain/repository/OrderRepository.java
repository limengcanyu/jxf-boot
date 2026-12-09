package org.asura.shardingsphere.domain.repository;

import java.util.List;
import java.util.Optional;

import org.asura.shardingsphere.domain.Order;
import org.asura.shardingsphere.domain.OrderStatus;
import org.asura.shardingsphere.domain.PageResult;

/**
 * 订单仓储：只暴露领域语义，不泄露 Mapper 与 SQL。
 */
public interface OrderRepository {

    Order save(Order order);

    Optional<Order> findById(Long id);

    Optional<Order> findByOrderNo(String orderNo);

    List<Order> findByUserId(Long userId);

    PageResult<Order> page(long current, long size);

    long count();

    void updateStatus(Long id, OrderStatus status);

    void deleteById(Long id);
}
