package org.asura.mybatisplus.sharding.jdbc.config;

import java.io.IOException;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.apache.shardingsphere.driver.api.yaml.YamlShardingSphereDataSourceFactory;

import org.asura.mybatisplus.sharding.jdbc.support.PhysicalDataSourceRegistry;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.io.ClassPathResource;

/**
 * 组装 ShardingSphere 逻辑数据源。
 *
 * <p>ShardingSphere-JDBC 5.5 已经没有 Spring Boot Starter，所以这里不用 {@code spring.datasource.url}，
 * 而是拿 Spring 管好的物理连接池 + 规则文件，直接调官方的 {@code YamlShardingSphereDataSourceFactory}。
 * 好处是物理池的连接数、超时、监控仍由 Spring/Druid 掌握，ShardingSphere 只负责路由。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ShardingProperties.class)
public class ShardingDataSourceConfiguration {

    /**
     * 物理库池 + 建表。{@code destroyMethod} 让 Spring 关闭时释放连接池。
     */
    @Bean(destroyMethod = "close")
    public PhysicalDataSourceRegistry physicalDataSourceRegistry(ShardingProperties properties) {
        return PhysicalDataSourceRegistry.create(properties);
    }

    /**
     * 逻辑数据源。标 {@code @Primary} 是因为 MP 的自动配置只认一个主数据源，
     * 而物理池已经打包进 {@link PhysicalDataSourceRegistry}，容器里不应再出现第二个候选。
     */
    @Bean
    @Primary
    public DataSource dataSource(PhysicalDataSourceRegistry registry, ShardingProperties properties)
            throws SQLException, IOException {
        byte[] rules = new ClassPathResource(properties.getRules()).getContentAsByteArray();
        return YamlShardingSphereDataSourceFactory.createDataSource(registry.asDataSourceMap(), rules);
    }
}
