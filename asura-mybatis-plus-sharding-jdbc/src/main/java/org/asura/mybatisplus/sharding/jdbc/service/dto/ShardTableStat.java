package org.asura.mybatisplus.sharding.jdbc.service.dto;

/**
 * 单个物理表的行数，用来展示分片落点。
 */
public record ShardTableStat(String dataSource, String table, long rows) {
}
