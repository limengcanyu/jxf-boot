package org.asura.mybatisplus.sharding.jdbc.web.dto;

import java.util.List;

import org.asura.mybatisplus.sharding.jdbc.service.dto.ShardTableStat;

/**
 * 分片落点快照：4 个物理表各有多少行。
 */
public record ShardDistributionResponse(List<Table> tables) {

    public static ShardDistributionResponse from(List<ShardTableStat> stats) {
        return new ShardDistributionResponse(stats.stream()
                .map(stat -> new Table(stat.dataSource(), stat.table(), stat.rows()))
                .toList());
    }

    public record Table(String dataSource, String table, long rows) {
    }
}
