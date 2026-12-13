package org.asura.mybatisplus.sharding.jdbc.service;

import java.util.List;

import org.asura.mybatisplus.sharding.jdbc.config.PhysicalDataSourceRegistry;
import org.asura.mybatisplus.sharding.jdbc.service.dto.ShardTableStat;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ShardInspectionServiceTest {

    private final PhysicalDataSourceRegistry registry = mock(PhysicalDataSourceRegistry.class);

    @Test
    void distributionWalksEveryPhysicalDatabaseAndTable() {
        when(registry.names()).thenReturn(List.of("ds_0", "ds_1"));
        when(registry.countRows("ds_0", "t_order_0")).thenReturn(3L);
        when(registry.countRows("ds_0", "t_order_1")).thenReturn(1L);
        when(registry.countRows("ds_1", "t_order_0")).thenReturn(2L);
        when(registry.countRows("ds_1", "t_order_1")).thenReturn(0L);

        List<ShardTableStat> stats = new ShardInspectionService(registry).distribution();

        assertThat(stats).containsExactly(
                new ShardTableStat("ds_0", "t_order_0", 3L),
                new ShardTableStat("ds_0", "t_order_1", 1L),
                new ShardTableStat("ds_1", "t_order_0", 2L),
                new ShardTableStat("ds_1", "t_order_1", 0L));
    }

    @Test
    void dataSourceOfFollowsTheSameModuloRuleAsTheRuleFile() {
        ShardInspectionService service = new ShardInspectionService(registry);

        assertThat(service.dataSourceOf(1L)).isEqualTo("ds_1");
        assertThat(service.dataSourceOf(2L)).isEqualTo("ds_0");
        assertThat(service.dataSourceOf(100L)).isEqualTo("ds_0");
    }
}