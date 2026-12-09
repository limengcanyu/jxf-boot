package org.asura.shardingsphere.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 规则文件与建表脚本的默认路径由 rule-set 推导，显式配置优先。
 */
class ShardingPropertiesTest {

    @Test
    void derivesRulesAndSchemaFromRuleSet() {
        ShardingProperties properties = new ShardingProperties();

        assertThat(properties.getDatabaseName()).isEqualTo("sharding_db");
        assertThat(properties.getRules()).isEqualTo("sharding/sharding-tables/rules.yaml");
        assertThat(properties.getSchema()).isEqualTo("sharding/sharding-tables/schema.sql");
    }

    @Test
    void switchingRuleSetMovesDefaultPaths() {
        ShardingProperties properties = new ShardingProperties();
        properties.setRuleSet("encrypt");

        assertThat(properties.getRules()).isEqualTo("sharding/encrypt/rules.yaml");
        assertThat(properties.getSchema()).isEqualTo("sharding/encrypt/schema.sql");
    }

    @Test
    void explicitPathsWinOverDerivedOnes() {
        ShardingProperties properties = new ShardingProperties();
        properties.setRuleSet("sharding-databases");
        properties.setRules("custom/rules.yaml");
        properties.setSchema("custom/schema.sql");

        assertThat(properties.getRules()).isEqualTo("custom/rules.yaml");
        assertThat(properties.getSchema()).isEqualTo("custom/schema.sql");
    }

    @Test
    void physicalDataSourceHasSaneDefaults() {
        ShardingProperties.PhysicalDataSource dataSource = new ShardingProperties.PhysicalDataSource();

        assertThat(dataSource.getDriverClassName()).isEqualTo("org.h2.Driver");
        assertThat(dataSource.getMaxActive()).isEqualTo(8);
        assertThat(dataSource.getValidationQuery()).isEqualTo("SELECT 1");
        assertThat(new ShardingProperties().getDataSources()).isEmpty();
    }
}
