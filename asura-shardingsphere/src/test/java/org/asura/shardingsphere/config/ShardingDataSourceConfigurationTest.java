package org.asura.shardingsphere.config;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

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
    void leavesYamlUntouchedWhenNoDatabaseNameLine() {
        String yaml = "rules:\n  - !SINGLE\n";

        assertThat(new String(ShardingDataSourceConfiguration.withDatabaseName(
                yaml.getBytes(StandardCharsets.UTF_8), "it_db"), StandardCharsets.UTF_8)).isEqualTo(yaml);
    }
}
