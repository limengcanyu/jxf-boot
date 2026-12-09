package org.asura.shardingsphere.web.dto;

import java.util.List;

/**
 * 巡检响应体：当前规格 + 物理库 + 每张物理表行数。
 */
public record ShardInfoResponse(String ruleSet, List<String> dataSources, List<ShardTableRow> tables) {

    /**
     * 一行物理表统计。
     */
    public record ShardTableRow(String dataSource, String table, long rows) {
    }
}
