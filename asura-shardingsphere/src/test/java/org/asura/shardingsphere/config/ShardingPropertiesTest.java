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
    void blankExplicitPathsFallBackToDerivedOnes() {
        ShardingProperties properties = new ShardingProperties();
        properties.setRuleSet("encrypt");
        properties.setRules("  ");
        properties.setSchema("");

        // 配置中心里留了空串最容易发生：空白等同于没配，不能拼出 "sharding/encrypt/"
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

        assertThat(dataSource.getDriverClassName()).isEqualTo("com.mysql.cj.jdbc.Driver");
        assertThat(dataSource.getMaxActive()).isEqualTo(8);
        assertThat(dataSource.getValidationQuery()).isEqualTo("SELECT 1");
        assertThat(new ShardingProperties().getDataSources()).isEmpty();
    }

    @Test
    void physicalDataSourceSettersRoundTrip() {
        ShardingProperties properties = new ShardingProperties();
        properties.setDatabaseName("it_custom");
        assertThat(properties.getDatabaseName()).isEqualTo("it_custom");

        ShardingProperties.PhysicalDataSource dataSource = new ShardingProperties.PhysicalDataSource();
        dataSource.setDriverClassName("com.mysql.cj.jdbc.Driver");
        dataSource.setUrl("jdbc:mysql://127.0.0.1:3306/demo");
        dataSource.setUsername("root");
        dataSource.setPassword("secret");
        dataSource.setInitialSize(2);
        dataSource.setMinIdle(3);
        dataSource.setMaxActive(9);
        dataSource.setValidationQuery("SELECT 2");

        assertThat(dataSource.getDriverClassName()).isEqualTo("com.mysql.cj.jdbc.Driver");
        assertThat(dataSource.getUrl()).isEqualTo("jdbc:mysql://127.0.0.1:3306/demo");
        assertThat(dataSource.getUsername()).isEqualTo("root");
        assertThat(dataSource.getPassword()).isEqualTo("secret");
        assertThat(dataSource.getInitialSize()).isEqualTo(2);
        assertThat(dataSource.getMinIdle()).isEqualTo(3);
        assertThat(dataSource.getMaxActive()).isEqualTo(9);
        assertThat(dataSource.getValidationQuery()).isEqualTo("SELECT 2");
    }
}
