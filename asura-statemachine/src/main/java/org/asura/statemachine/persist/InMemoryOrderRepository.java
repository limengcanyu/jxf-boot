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
import java.util.concurrent.atomic.AtomicReference;

/**
 * 订单存储（演示用内存实现）。
 * <p>
 * 真实项目里把本类换成 JPA/MyBatis 的 Repository 即可，上层只依赖这里暴露的几个方法。
 * 注意：状态机的状态不在这里另存一份，{@link Order#status()} 就是唯一事实来源。
 * <p>
 * 四个方法都是原子的，对应真实库里"唯一索引 + 单条 UPDATE"的能力：
 * <ul>
 *   <li>{@link #saveIfOrderNoAbsent} 是"订单号唯一索引"——先查再存会放过并发重复；</li>
 *   <li>{@link #updateStatus} 是"只有 UPDATE status 一条语句"——先查整行再整行写回，
 *       会把并发期间别人改的其它字段覆盖回旧值；</li>
 *   <li>{@link #updateStatusIfMatches} 是"带前置状态的 UPDATE"，即乐观锁——只写目标状态的话，
 *       拿着旧快照的实例会把别人刚写好的状态盖回去；</li>
 *   <li>{@link #findByOrderNo} 走 orderNo→orderId 索引，不会返回索引里那份过期快照。</li>
 * </ul>
 */
@Component
public class InMemoryOrderRepository {

    private final Map<String, Order> storage = new ConcurrentHashMap<>();

    /** orderNo → orderId。只存 id 不存整行，避免状态更新后索引里留下过期快照。 */
    private final Map<String, String> orderNoIndex = new ConcurrentHashMap<>();

    /**
     * 直接放入，<b>不做订单号唯一性检查</b>，也不保证与订单号索引一致的原子性。
     * <p>
     * 只给"预置数据 / 测试"用：两个不同 orderId 用同一个 orderNo 时，"后者覆盖前者"的 id 映射会让
     * 前者成为查不到的孤儿行。生产路径一律走 {@link #saveIfOrderNoAbsent}。
     */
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
     * <p>
     * <b>它只保证"不丢其它字段"，不保证"状态没被别人改过"</b>：调用方拿着自己以为的当前状态来写，
     * 期间若被推进过，这里会直接把新状态盖回去（CREATED→CANCELLED 盖掉 PAID）。需要"按快照落地"
     * 时用 {@link #updateStatusIfMatches}。
     */
    public Optional<Order> updateStatus(String orderId, OrderStatus status) {
        Instant now = Instant.now();
        return Optional.ofNullable(storage.computeIfPresent(orderId,
                (id, order) -> order.withStatus(status, now)));
    }

    /**
     * 带前置状态的原子更新（Compare-And-Set），对应真实库的
     * {@code UPDATE orders SET status=? WHERE order_id=? AND status=?}。
     * <p>
     * 只在该行当前状态仍等于 {@code expected} 时才写入；否则原样返回该行（不改任何字段），
     * 由调用方区分"订单不存在"和"状态已被推进"——两者都返回空，但语义完全不同。
     */
    public Optional<Order> updateStatusIfMatches(String orderId, OrderStatus expected, OrderStatus target) {
        Instant now = Instant.now();
        AtomicReference<Order> updated = new AtomicReference<>();
        storage.computeIfPresent(orderId, (id, order) -> {
            if (order.status() != expected) {
                // 返回同一个实例表示"这一行不变"，不能返回 null（computeIfPresent 会删条目）
                return order;
            }
            Order next = order.withStatus(target, now);
            updated.set(next);
            return next;
        });
        return Optional.ofNullable(updated.get());
    }
}