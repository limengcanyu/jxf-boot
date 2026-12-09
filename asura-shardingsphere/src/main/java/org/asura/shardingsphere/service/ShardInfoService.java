package org.asura.shardingsphere.service;

import java.util.ArrayList;
import java.util.List;

import org.asura.shardingsphere.config.ShardingProperties;
import org.asura.shardingsphere.service.dto.ShardTableStat;
import org.asura.shardingsphere.support.PhysicalDataSourceRegistry;
import org.springframework.stereotype.Service;

/**
 * 巡检：当前规格是什么、物理库有哪些、每张物理表各多少行。
 *
 * <p>不用翻 SQL 日志就能确认数据落在哪儿——这对分片示例比任何断言都直观。
 */
@Service
public class ShardInfoService {

    private final PhysicalDataSourceRegistry registry;

    private final ShardingProperties properties;

    public ShardInfoService(PhysicalDataSourceRegistry registry, ShardingProperties properties) {
        this.registry = registry;
        this.properties = properties;
    }

    public String ruleSet() {
        return properties.getRuleSet();
    }

    public List<String> dataSources() {
        return registry.names();
    }

    /**
     * 遍历每个物理库的每张表。表名来自物理元数据，不预设，换规格不用改代码。
     */
    public List<ShardTableStat> distribution() {
        List<ShardTableStat> stats = new ArrayList<>();
        for (String dataSource : registry.names()) {
            for (String table : registry.listTables(dataSource)) {
                stats.add(new ShardTableStat(dataSource, table, registry.countRows(dataSource, table)));
            }
        }
        return stats;
    }
}
