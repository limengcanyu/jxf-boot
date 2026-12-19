package org.asura.shardingsphere.testsupport;

import java.util.LinkedHashMap;
import java.util.Map;

import org.asura.shardingsphere.service.ShardInfoService;
import org.asura.shardingsphere.service.dto.ShardTableStat;

/**
 * 物理表行数快照。集成测试用"前后差值"断言，因为它们共享同一个 Spring 上下文和同一份内存库。
 */
public final class ShardCounts {

    private ShardCounts() {
    }

    /**
     * key 形如 {@code ds_0.t_order_0}。
     */
    public static Map<String, Long> snapshot(ShardInfoService info) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (ShardTableStat stat : info.distribution()) {
            counts.put(stat.dataSource() + "." + stat.table(), stat.rows());
        }
        return counts;
    }

    public static long delta(Map<String, Long> before, Map<String, Long> after, String key) {
        return after.getOrDefault(key, 0L) - before.getOrDefault(key, 0L);
    }

    /**
     * 所有匹配的表增量之和。
     */
    public static long deltaSum(Map<String, Long> before, Map<String, Long> after, String keyPart) {
        return after.entrySet().stream()
                .filter(entry -> entry.getKey().contains(keyPart))
                .mapToLong(entry -> entry.getValue() - before.getOrDefault(entry.getKey(), 0L))
                .sum();
    }
}
