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
 * <p>
 * 三个方法都是原子的，对应真实库里"唯一索引 + 单条 UPDATE"的能力：
 * <ul>
 *   <li>{@link #saveIfOrderNoAbsent} 是"订单号唯一索引"——先查再存会放过并发重复；</li>
 *   <li>{@link #updateStatus} 是"只有 UPDATE status 一条语句"——先查整行再整行写回，
 *       会把并发期间别人改的其它字段覆盖回旧值；</li>
 *   <li>{@link #findByOrderNo} 走 orderNo→orderId 索引，不会返回索引里那份过期快照。</li>
 * </ul>
 */
@Component
public class InMemoryOrderRepository {

    private final Map<String, Order> storage = new ConcurrentHashMap<>();

    /** orderNo → orderId。只存 id 不存整行，避免状态更新后索引里留下过期快照。 */
    private final Map<String, String> orderNoIndex = new ConcurrentHashMap<>();

    public Order save(Order order) {
        storage.put(order.orderId(), order);
        orderNoIndex.put(order.orderNo(), order.orderId());
        return order;
    }

    /**
     * 原子创建：订单号已被占用时返回空，绝不覆盖已有订单。
     */
    public Optional<Order> saveIfOrderNoAbsent(Order order) {
        if (orderNoIndex.putIfAbsent(order.orderNo(), order.orderId()) != null) {
            return Optional.empty();
        }
        storage.put(order.orderId(), order);
        return Optional.of(order);
    }

    public Optional<Order> findById(String orderId) {
        return Optional.ofNullable(storage.get(orderId));
    }

    public Optional<Order> findByOrderNo(String orderNo) {
        return Optional.ofNullable(orderNoIndex.get(orderNo)).flatMap(this::findById);
    }

    public List<Order> findAll() {
        return storage.values().stream()
                // 同一毫秒创建的订单靠 id 兜底，否则顺序取决于哈希
                .sorted(Comparator.comparing(Order::createdAt).thenComparing(Order::orderId))
                .toList();
    }

    /**
     * 只更新状态并刷新 updatedAt，其余字段保持当前值（读改写由 {@code computeIfPresent} 保证原子）。
     */
    public Optional<Order> updateStatus(String orderId, OrderStatus status) {
        Instant now = Instant.now();
        return Optional.ofNullable(storage.computeIfPresent(orderId,
                (id, order) -> order.withStatus(status, now)));
    }
}