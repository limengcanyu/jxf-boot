package org.asura.shardingsphere.service.dto;

/**
 * 一张物理表的行数。
 */
public record ShardTableStat(String dataSource, String table, long rows) {
}
