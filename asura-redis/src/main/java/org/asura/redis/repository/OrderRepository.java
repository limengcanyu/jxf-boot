package org.asura.redis.repository;

import org.asura.redis.domain.Order;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 模拟"慢查询"的订单仓储：用内存 Map 代替数据库，方便观察缓存命中效果。
 *
 * <p>生产里这一层就是 MyBatis / JPA，{@link #loadCount()} 换成慢查询日志即可。</p>
 */
@Repository
public class OrderRepository {

    private static final Logger log = LoggerFactory.getLogger(OrderRepository.class);

    private final Map<String, Order> store = new ConcurrentHashMap<>();
    private final AtomicInteger loadCount = new AtomicInteger();
    private final long latencyMillis;

    public OrderRepository(@Value("${asura.redis.demo.load-latency-millis:30}") long latencyMillis) {
        this.latencyMillis = latencyMillis;
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        store.put("O-1001", new Order("O-1001", "U-1", new BigDecimal("128.00"), "PAID", now));
        store.put("O-1002", new Order("O-1002", "U-2", new BigDecimal("59.90"), "CREATED", now));
        store.put("O-1003", new Order("O-1003", "U-1", new BigDecimal("999.00"), "SHIPPED", now));
    }

    public Optional<Order> findById(String id) {
        loadCount.incrementAndGet();
        if (latencyMillis > 0) {
            try {
                Thread.sleep(latencyMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("查询被中断", e);
            }
        }
        return Optional.ofNullable(store.get(id));
    }

    /** 回源次数：用来验证缓存是否真的挡住了查询。 */
    public int loadCount() {
        return loadCount.get();
    }

    public void resetLoadCount() {
        loadCount.set(0);
    }

    public void save(Order order) {
        store.put(order.id(), order);
        log.debug("订单已落库 id={}", order.id());
    }
}