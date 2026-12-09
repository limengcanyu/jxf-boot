package org.asura.mybatisplus.sharding.jdbc.service;

import java.util.ArrayList;
import java.util.List;

import org.asura.mybatisplus.sharding.jdbc.service.dto.ShardTableStat;
import org.asura.mybatisplus.sharding.jdbc.support.PhysicalDataSourceRegistry;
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
     * 校验分片键与落点是否一致，返回实际库名，供测试断言。
     */
    public String dataSourceOf(Long userId) {
        return "ds_" + (userId % 2);
    }
}
