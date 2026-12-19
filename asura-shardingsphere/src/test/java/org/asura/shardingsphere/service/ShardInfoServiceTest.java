package org.asura.shardingsphere.service;

import java.util.List;

import org.asura.shardingsphere.config.PhysicalDataSourceRegistry;
import org.asura.shardingsphere.config.ShardingProperties;
import org.asura.shardingsphere.service.dto.ShardTableStat;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ShardInfoServiceTest {

    private final PhysicalDataSourceRegistry registry = mock(PhysicalDataSourceRegistry.class);

    @Test
    void exposesTheActiveRuleSet() {
        ShardingProperties properties = new ShardingProperties();
        properties.setRuleSet("encrypt");

        assertThat(new ShardInfoService(registry, properties).ruleSet()).isEqualTo("encrypt");
    }

    @Test
    void distributionWalksEveryTableReportedByMetadata() {
        when(registry.names()).thenReturn(List.of("ds_0", "ds_1"));
        when(registry.listTables("ds_0")).thenReturn(List.of("t_order_0", "t_order_1"));
        when(registry.listTables("ds_1")).thenReturn(List.of("t_order"));
        when(registry.countRows("ds_0", "t_order_0")).thenReturn(2L);
        when(registry.countRows("ds_0", "t_order_1")).thenReturn(1L);
        when(registry.countRows("ds_1", "t_order")).thenReturn(3L);
        ShardInfoService service = new ShardInfoService(registry, new ShardingProperties());

        assertThat(service.dataSources()).containsExactly("ds_0", "ds_1");
        assertThat(service.distribution()).containsExactly(
                new ShardTableStat("ds_0", "t_order_0", 2L),
                new ShardTableStat("ds_0", "t_order_1", 1L),
                new ShardTableStat("ds_1", "t_order", 3L));
    }
}
