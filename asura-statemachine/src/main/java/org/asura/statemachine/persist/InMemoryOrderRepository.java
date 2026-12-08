package org.asura.statemachine.persist;

import org.asura.statemachine.domain.Order;
import org.asura.statemachine.domain.OrderStatus;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 订单存储（演示用内存实现）。
 * <p>
 * 真实项目里把本类换成 JPA/MyBatis 的 Repository 即可，上层只依赖这里暴露的几个方法。
 * 注意：状态机的状态不在这里另存一份，{@link Order#status()} 就是唯一事实来源。
 */
@Component
public class InMemoryOrderRepository {

    private final Map<String, Order> storage = new ConcurrentHashMap<>();

    public Order save(Order order) {
        storage.put(order.orderId(), order);
        return order;
    }

    public Optional<Order> findById(String orderId) {
        return Optional.ofNullable(storage.get(orderId));
    }

    public Optional<Order> findByOrderNo(String orderNo) {
        return storage.values().stream()
                .filter(order -> order.orderNo().equals(orderNo))
                .findFirst();
    }

    public List<Order> findAll() {
        return storage.values().stream()
                .sorted(Comparator.comparing(Order::createdAt))
                .toList();
    }

    /**
     * 只更新状态并刷新 updatedAt，其余字段保持数据库里的值。
     */
    public Optional<Order> updateStatus(String orderId, OrderStatus status) {
        return findById(orderId).map(order -> save(order.withStatus(status, Instant.now())));
    }
}