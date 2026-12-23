package org.asura.mybatisplus.sharding.jdbc.service;

import java.util.List;

import org.asura.mybatisplus.sharding.jdbc.config.PhysicalDataSourceRegistry;
import org.asura.mybatisplus.sharding.jdbc.service.dto.ShardTableStat;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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

    @Test
    void dataSourceOfRejectsNonPositiveKeyInsteadOfReturningDs_1() {
        ShardInspectionService service = new ShardInspectionService(registry);

        // 改造前这里返回 "ds_-1"：一个看起来合法、实际不存在的库名，负数就这么静默流过了校验
        assertThatThrownBy(() -> service.dataSourceOf(-1L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("分库键");
    }
}