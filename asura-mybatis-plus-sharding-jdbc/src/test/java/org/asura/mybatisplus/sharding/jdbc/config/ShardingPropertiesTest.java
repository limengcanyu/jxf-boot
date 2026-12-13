package org.asura.mybatisplus.sharding.jdbc.config;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ShardingPropertiesTest {

    @Test
    void hasDefaultsMatchingTheBundledRuleFile() {
        ShardingProperties properties = new ShardingProperties();

        assertThat(properties.getDatabaseName()).isEqualTo("sharding_db");
        assertThat(properties.getRules()).isEqualTo("sharding-rules.yaml");
        assertThat(properties.getSchema()).isEqualTo("db/schema.sql");
        assertThat(properties.getDataSources()).isEmpty();
    }

    @Test
    void physicalDataSourceDefaultsAreSane() {
        ShardingProperties.PhysicalDataSource dataSource = new ShardingProperties.PhysicalDataSource();

        assertThat(dataSource.getDriverClassName()).isEqualTo("com.mysql.cj.jdbc.Driver");
        assertThat(dataSource.getInitialSize()).isEqualTo(1);
        assertThat(dataSource.getMinIdle()).isEqualTo(1);
        assertThat(dataSource.getMaxActive()).isEqualTo(8);
        assertThat(dataSource.getValidationQuery()).isEqualTo("SELECT 1");
    }

    @Test
    void settersFeedTheRegistryVerbatim() {
        ShardingProperties properties = new ShardingProperties();
        properties.setDatabaseName("db");
        properties.setRules("rules.yaml");
        properties.setSchema("schema.sql");

        ShardingProperties.PhysicalDataSource ds = new ShardingProperties.PhysicalDataSource();
        ds.setUrl("jdbc:mysql://host:3306/db0");
        ds.setDriverClassName("com.mysql.cj.jdbc.Driver");
        ds.setUsername("asura");
        ds.setPassword("secret");
        ds.setInitialSize(3);
        ds.setMinIdle(2);
        ds.setMaxActive(16);
        ds.setValidationQuery("SELECT 1");
        Map<String, ShardingProperties.PhysicalDataSource> map = new LinkedHashMap<>();
        map.put("ds_0", ds);
        properties.setDataSources(map);

        assertThat(properties.getDatabaseName()).isEqualTo("db");
        assertThat(properties.getRules()).isEqualTo("rules.yaml");
        assertThat(properties.getSchema()).isEqualTo("schema.sql");
        assertThat(properties.getDataSources()).containsKey("ds_0");
        assertThat(ds.getUrl()).isEqualTo("jdbc:mysql://host:3306/db0");
        assertThat(ds.getUsername()).isEqualTo("asura");
        assertThat(ds.getPassword()).isEqualTo("secret");
        assertThat(ds.getInitialSize()).isEqualTo(3);
        assertThat(ds.getMinIdle()).isEqualTo(2);
        assertThat(ds.getMaxActive()).isEqualTo(16);
    }
}