package org.asura.statemachine.persist;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.asura.statemachine.domain.Order;
import org.asura.statemachine.domain.OrderStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 内存仓储：状态机的"事实来源"就在这里，方法语义必须稳定。
 *
 * <p>两个容易写错的地方：{@code findAll} 必须按创建时间排序（前端列表依赖这个顺序），
 * {@code updateStatus} 只动状态与更新时间，不能把其它字段覆盖成 null。</p>
 */
class InMemoryOrderRepositoryTest {

    private final InMemoryOrderRepository repository = new InMemoryOrderRepository();

    private static Order order(String id, String no, OrderStatus status, String createdAt) {
        Instant at = Instant.parse(createdAt);
        return new Order(id, no, status, "alice", "备注", at, at);
    }

    @Test
    @DisplayName("按 orderId 存取；orderNo 也能查到")
    void saveAndFind() {
        Order saved = order("o-1", "NO-1", OrderStatus.CREATED, "2026-01-01T00:00:00Z");

        assertThat(repository.save(saved)).isSameAs(saved);
        assertThat(repository.findById("o-1")).contains(saved);
        assertThat(repository.findByOrderNo("NO-1")).contains(saved);
        assertThat(repository.findById("missing")).isEmpty();
        assertThat(repository.findByOrderNo("missing")).isEmpty();
    }

    @Test
    @DisplayName("findAll 按创建时间升序，而不是插入顺序或哈希顺序")
    void findAllSortedByCreatedAt() {
        repository.save(order("o-3", "NO-3", OrderStatus.CREATED, "2026-01-03T00:00:00Z"));
        repository.save(order("o-1", "NO-1", OrderStatus.CREATED, "2026-01-01T00:00:00Z"));
        repository.save(order("o-2", "NO-2", OrderStatus.CREATED, "2026-01-02T00:00:00Z"));

        assertThat(repository.findAll()).extracting(Order::orderId)
                .containsExactly("o-1", "o-2", "o-3");
    }

    @Test
    @DisplayName("updateStatus 只改状态与 updatedAt，业务字段原样保留")
    void updateStatusKeepsOtherFields() {
        repository.save(order("o-1", "NO-1", OrderStatus.CREATED, "2026-01-01T00:00:00Z"));

        Order updated = repository.updateStatus("o-1", OrderStatus.PAID).orElseThrow();

        assertThat(updated.status()).isEqualTo(OrderStatus.PAID);
        assertThat(updated.orderNo()).isEqualTo("NO-1");
        assertThat(updated.createdBy()).isEqualTo("alice");
        assertThat(updated.remark()).isEqualTo("备注");
        assertThat(updated.createdAt()).isEqualTo(Instant.parse("2026-01-01T00:00:00Z"));
        assertThat(updated.updatedAt()).isAfterOrEqualTo(updated.createdAt());
    }

    @Test
    @DisplayName("更新不存在的订单返回空，不抛异常（由上层决定报 404）")
    void updateStatusMissing() {
        assertThat(repository.updateStatus("missing", OrderStatus.PAID)).isEmpty();
        assertThat(repository.findAll()).isEqualTo(List.of());
    }

    @Test
    @DisplayName("条件更新：状态仍是期望值时写入，其它字段不动")
    void updateStatusIfMatchesHits() {
        repository.save(order("o-1", "NO-1", OrderStatus.CREATED, "2026-01-01T00:00:00Z"));

        Order updated = repository.updateStatusIfMatches("o-1", OrderStatus.CREATED, OrderStatus.PAID).orElseThrow();

        assertThat(updated.status()).isEqualTo(OrderStatus.PAID);
        assertThat(updated.orderNo()).isEqualTo("NO-1");
        assertThat(updated.createdBy()).isEqualTo("alice");
        assertThat(repository.findById("o-1").orElseThrow().status()).isEqualTo(OrderStatus.PAID);
    }

    @Test
    @DisplayName("条件更新：状态已被推进时返回空且一个字段都不改（等价 UPDATE ... WHERE status=?）")
    void updateStatusIfMatchesMisses() {
        repository.save(order("o-1", "NO-1", OrderStatus.PAID, "2026-01-01T00:00:00Z"));

        assertThat(repository.updateStatusIfMatches("o-1", OrderStatus.CREATED, OrderStatus.CANCELLED)).isEmpty();

        Order stored = repository.findById("o-1").orElseThrow();
        assertThat(stored.status()).isEqualTo(OrderStatus.PAID);
        assertThat(repository.findAll()).hasSize(1);
    }

    @Test
    @DisplayName("条件更新：订单不存在时返回空，并且不会因为 computeIfPresent 返回 null 把缓存搞坏")
    void updateStatusIfMatchesMissing() {
        assertThat(repository.updateStatusIfMatches("missing", OrderStatus.CREATED, OrderStatus.PAID)).isEmpty();
        assertThat(repository.findAll()).isEqualTo(List.of());
    }

    @Test
    @DisplayName("saveIfOrderNoAbsent：订单号已被占用时返回空，且不覆盖原订单")
    void saveIfOrderNoAbsentRejectsDuplicate() {
        Order first = order("o-1", "NO-1", OrderStatus.CREATED, "2026-01-01T00:00:00Z");
        assertThat(repository.saveIfOrderNoAbsent(first)).contains(first);

        Order second = order("o-2", "NO-1", OrderStatus.CREATED, "2026-01-02T00:00:00Z");
        assertThat(repository.saveIfOrderNoAbsent(second)).isEmpty();

        assertThat(repository.findByOrderNo("NO-1")).contains(first);
        assertThat(repository.findById("o-2")).isEmpty();
    }

    @Test
    @DisplayName("saveIfOrderNoAbsent：并发抢同一个订单号，只能有一个成功")
    void saveIfOrderNoAbsentIsAtomic() throws Exception {
        int threads = 16;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                String orderId = "o-" + i;
                results.add(pool.submit(() -> {
                    start.await();
                    return repository.saveIfOrderNoAbsent(
                            order(orderId, "NO-SAME", OrderStatus.CREATED, "2026-01-01T00:00:00Z")).isPresent();
                }));
            }
            start.countDown();

            long winners = 0;
            for (Future<Boolean> result : results) {
                if (result.get(30, TimeUnit.SECONDS)) {
                    winners++;
                }
            }
            assertThat(winners).isEqualTo(1);
            assertThat(repository.findAll()).hasSize(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("findByOrderNo 返回的是最新状态，索引里不能留过期快照")
    void findByOrderNoSeesLatestStatus() {
        repository.save(order("o-1", "NO-1", OrderStatus.CREATED, "2026-01-01T00:00:00Z"));

        repository.updateStatus("o-1", OrderStatus.PAID);

        assertThat(repository.findByOrderNo("NO-1")).get()
                .extracting(Order::status).isEqualTo(OrderStatus.PAID);
    }

    @Test
    @DisplayName("创建时间相同时按 orderId 兜底排序，结果稳定可复现")
    void findAllBreaksTiesById() {
        repository.save(order("o-b", "NO-B", OrderStatus.CREATED, "2026-01-01T00:00:00Z"));
        repository.save(order("o-a", "NO-A", OrderStatus.CREATED, "2026-01-01T00:00:00Z"));

        assertThat(repository.findAll()).extracting(Order::orderId).containsExactly("o-a", "o-b");
    }
}
