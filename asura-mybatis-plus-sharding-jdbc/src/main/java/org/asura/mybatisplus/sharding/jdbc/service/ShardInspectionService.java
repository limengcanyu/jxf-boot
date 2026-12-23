package org.asura.mybatisplus.sharding.jdbc.service;

import java.util.ArrayList;
import java.util.List;

import org.asura.mybatisplus.sharding.jdbc.domain.ShardKeys;
import org.asura.mybatisplus.sharding.jdbc.service.dto.ShardTableStat;
import org.asura.mybatisplus.sharding.jdbc.config.PhysicalDataSourceRegistry;
import org.springframework.stereotype.Service;

/**
 * 分片落点检查：绕过 ShardingSphere，直接连物理库数每张表的行数。
 *
 * <p>物理表清单与规则文件里的 {@code actualDataNodes: ds_${0..1}.t_order_${0..1}} 一一对应，
 * 改分片规则时这里要同步——这是刻意的：它是一张"看得见的分布表"，不适合做成动态推导。
 */
@Service
public class ShardInspectionService {

    private static final List<String> PHYSICAL_TABLES = List.of("t_order_0", "t_order_1");

    private final PhysicalDataSourceRegistry registry;

    public ShardInspectionService(PhysicalDataSourceRegistry registry) {
        this.registry = registry;
    }

    public List<ShardTableStat> distribution() {
        List<ShardTableStat> stats = new ArrayList<>();
        for (String dataSource : registry.names()) {
            for (String table : PHYSICAL_TABLES) {
                stats.add(new ShardTableStat(dataSource, table, registry.countRows(dataSource, table)));
            }
        }
        return stats;
    }

    /**
     * 分库键 → 物理库名，供测试与运维核对落点。与真正路由用的是同一份规则（{@link ShardKeys}），
     * 早先这里自己写了一遍 {@code "ds_" + userId % 2}，负数会返回一个不存在的 {@code ds_-1}。
     */
    public String dataSourceOf(Long userId) {
        return ShardKeys.databaseOf(userId);
    }
}
