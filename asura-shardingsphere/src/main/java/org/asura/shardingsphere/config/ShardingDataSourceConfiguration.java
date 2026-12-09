package org.asura.shardingsphere.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.apache.shardingsphere.driver.api.yaml.YamlShardingSphereDataSourceFactory;

import org.asura.shardingsphere.support.PhysicalDataSourceRegistry;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.io.ClassPathResource;

/**
 * 组装 ShardingSphere 逻辑数据源。
 *
 * <p>5.4 之后 ShardingSphere 不再提供 Spring Boot Starter，所以不配 {@code spring.datasource.url}，
 * 而是用 Spring 管好的物理连接池 + 规则 YAML 直接调 {@code YamlShardingSphereDataSourceFactory}。
 * 规则 YAML 里只写规则，不写 dataSources——写在一起会因为反射重建 pool properties 而 NPE。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ShardingProperties.class)
public class ShardingDataSourceConfiguration {

    @Bean(destroyMethod = "close")
    public PhysicalDataSourceRegistry physicalDataSourceRegistry(ShardingProperties properties) {
        return PhysicalDataSourceRegistry.create(properties);
    }

    @Bean
    @Primary
    public DataSource dataSource(PhysicalDataSourceRegistry registry, ShardingProperties properties)
            throws SQLException, IOException {
        byte[] rules = withDatabaseName(new ClassPathResource(properties.getRules()).getContentAsByteArray(),
                properties.getDatabaseName());
        return YamlShardingSphereDataSourceFactory.createDataSource(registry.asDataSourceMap(), rules);
    }

    /**
     * 把规则文件里的 {@code databaseName} 换成配置值。
     *
     * <p>不换也能跑，代价是逻辑库名被写死在 YAML 里：同一 JVM 里起第二个上下文（集成测试、
     * 多数据源共存）会撞同一个逻辑库名。规则文件仍然自带一个默认值，单独看文件也能知道库名。
     */
    static byte[] withDatabaseName(byte[] rules, String databaseName) {
        String yaml = new String(rules, StandardCharsets.UTF_8);
        String replaced = yaml.replaceFirst("(?m)^databaseName:.*$", "databaseName: " + databaseName);
        return replaced.getBytes(StandardCharsets.UTF_8);
    }
}
