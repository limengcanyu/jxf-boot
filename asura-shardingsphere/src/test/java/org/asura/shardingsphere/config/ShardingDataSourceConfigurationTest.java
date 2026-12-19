package org.asura.shardingsphere.config;

import java.nio.charset.StandardCharsets;

import javax.sql.DataSource;

import org.apache.shardingsphere.driver.api.yaml.YamlShardingSphereDataSourceFactory;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 规则文件里的逻辑库名由配置覆盖：同一 JVM 起多个上下文时不能撞同名库。
 */
class ShardingDataSourceConfigurationTest {

    @Test
    void replacesDatabaseNameOnly() {
        String yaml = "databaseName: sharding_db\nrules:\n  - !SINGLE\n    tables:\n      - \"*.*\"\n";

        String replaced = new String(ShardingDataSourceConfiguration.withDatabaseName(
                yaml.getBytes(StandardCharsets.UTF_8), "it_db"), StandardCharsets.UTF_8);

        assertThat(replaced).startsWith("databaseName: it_db\n");
        assertThat(replaced).contains("!SINGLE");
    }

    @Test
    void registryBeanIsBuiltFromProperties() {
        ShardingDataSourceConfiguration configuration = new ShardingDataSourceConfiguration();

        PhysicalDataSourceRegistry registry = configuration.physicalDataSourceRegistry(new ShardingProperties());

        assertThat(registry.names()).isEmpty();
        registry.close();
    }

    @Test
    void dataSourceBeanHandsRulesWithConfiguredDatabaseNameToShardingSphere() throws Exception {
        ShardingDataSourceConfiguration configuration = new ShardingDataSourceConfiguration();
        PhysicalDataSourceRegistry registry = mock(PhysicalDataSourceRegistry.class);
        when(registry.asDataSourceMap()).thenReturn(java.util.Map.of());
        ShardingProperties properties = new ShardingProperties();
        properties.setDatabaseName("it_db");
        DataSource expected = mock(DataSource.class);

        byte[][] captured = new byte[1][];
        try (MockedStatic<YamlShardingSphereDataSourceFactory> factory =
                     Mockito.mockStatic(YamlShardingSphereDataSourceFactory.class)) {
            factory.when(() -> YamlShardingSphereDataSourceFactory.createDataSource(anyMap(), any(byte[].class)))
                    .thenAnswer(invocation -> {
                        captured[0] = invocation.getArgument(1);
                        return expected;
                    });

            DataSource created = configuration.dataSource(registry, properties);

            assertThat(created).isSameAs(expected);
        }

        // 规则文件里的 databaseName 必须被配置值覆盖，否则同 JVM 起第二个上下文会撞同名逻辑库
        assertThat(new String(captured[0], StandardCharsets.UTF_8))
                .contains("databaseName: it_db")
                .doesNotContain("databaseName: sharding_db");
    }

    @Test
    void leavesYamlUntouchedWhenNoDatabaseNameLine() {
        String yaml = "rules:\n  - !SINGLE\n";

        assertThat(new String(ShardingDataSourceConfiguration.withDatabaseName(
                yaml.getBytes(StandardCharsets.UTF_8), "it_db"), StandardCharsets.UTF_8)).isEqualTo(yaml);
    }
}
