package org.asura.mybatisplus.sharding.jdbc.config;

import java.util.Map;

import javax.sql.DataSource;

import org.apache.shardingsphere.driver.jdbc.core.datasource.ShardingSphereDataSource;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ShardingDataSourceConfigurationTest {

    private final ShardingDataSourceConfiguration configuration = new ShardingDataSourceConfiguration();

    @Test
    void physicalRegistryBeanDelegatesAndPropagatesFailures() {
        ShardingProperties.PhysicalDataSource ds = new ShardingProperties.PhysicalDataSource();
        ds.setUrl("jdbc:mysql://127.0.0.1:3306/asura_shard_0");
        ds.setDriverClassName("com.example.NotADriver");
        ds.setInitialSize(0);
        ShardingProperties properties = new ShardingProperties();
        properties.setDataSources(Map.of("ds_0", ds));

        assertThatThrownBy(() -> configuration.physicalDataSourceRegistry(properties))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ds_0");
    }

    @Test
    void physicalRegistryBeanToleratesAZeroDataSourceConfig() {
        // 不配任何物理库时不该启动报错（单库演示、只跑规则解析的场景会用到）
        PhysicalDataSourceRegistry registry =
                configuration.physicalDataSourceRegistry(new ShardingProperties());

        assertThat(registry.names()).isEmpty();
    }

    @Test
    void dataSourceBeanBuildsTheLogicalDataSourceFromTheClasspathRules() throws Exception {
        PhysicalDataSourceRegistry registry = mock(PhysicalDataSourceRegistry.class);
        when(registry.asDataSourceMap()).thenReturn(Map.of());
        ShardingProperties properties = new ShardingProperties();
        // 空规则文件：不引用任何物理库，所以这里不连库也能把逻辑数据源建出来
        properties.setRules("empty-sharding-rules.yaml");

        DataSource dataSource = configuration.dataSource(registry, properties);

        assertThat(dataSource).isInstanceOf(ShardingSphereDataSource.class);
    }

    @Test
    void missingRulesFileFailsWithIoException() {
        ShardingProperties properties = new ShardingProperties();
        properties.setRules("no-such-rules.yaml");

        assertThatThrownBy(() -> configuration.dataSource(mock(PhysicalDataSourceRegistry.class), properties))
                .isInstanceOf(java.io.IOException.class);
    }
}