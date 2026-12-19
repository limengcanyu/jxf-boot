package org.asura.schedule.persist;

import org.asura.schedule.domain.SettlementRecord;
import org.asura.schedule.domain.SettlementStatus;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 结算单存储。演示用内存实现，换数据库只换这一个类。
 * <p>
 * 种子数据里特意留了两笔"必然失败"的单（orderNo 以 {@code ERR} 结尾）：
 * 一笔用来观察重试到 DEAD 的全过程，一笔留给并发测试。
 */
@Repository
public class InMemorySettlementRepository {

    private final Map<String, SettlementRecord> store = new ConcurrentHashMap<>();

    public InMemorySettlementRepository() {
        reset();
    }

    /**
     * 重建种子数据。测试用：重复跑用例时不用关心上一轮的残留。
     */
    public void reset() {
        store.clear();
        seed("S-1", "ORD-1001", "128.00");
        seed("S-2", "ORD-1002", "256.50");
        seed("S-3", "ORD-1003", "64.00");
        seed("S-4", "ORD-1004ERR", "99.00");
        seed("S-5", "ORD-1005ERR", "15.00");
        seed("S-6", "ORD-1006", "512.00");
    }

    private void seed(String id, String orderNo, String amount) {
        store.put(id, new SettlementRecord(id, orderNo, new BigDecimal(amount),
                SettlementStatus.PENDING, 0, null, java.time.Instant.now()));
    }

    public List<SettlementRecord> findRetryable(int maxRetry, int limit) {
        return store.values().stream()
                .filter(record -> record.status().retryable(maxRetry, record.attempts()))
                .sorted(Comparator.comparing(SettlementRecord::id))
                .limit(limit)
                .toList();
    }

    public Optional<SettlementRecord> find(String id) {
        return Optional.ofNullable(store.get(id));
    }

    public void save(SettlementRecord record) {
        store.put(record.id(), record);
    }

    public List<SettlementRecord> findAll() {
        return new ArrayList<>(store.values());
    }

    public Map<SettlementStatus, Long> countByStatus() {
        Map<SettlementStatus, Long> counts = new EnumMap<>(SettlementStatus.class);
        for (SettlementStatus status : SettlementStatus.values()) {
            counts.put(status, 0L);
        }
        store.values().forEach(record -> counts.merge(record.status(), 1L, Long::sum));
        return counts;
    }

    public long countByStatuses(Set<SettlementStatus> statuses) {
        return store.values().stream().filter(record -> statuses.contains(record.status())).count();
    }
}