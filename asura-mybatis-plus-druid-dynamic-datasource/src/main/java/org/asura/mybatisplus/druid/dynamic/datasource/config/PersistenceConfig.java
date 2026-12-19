package org.asura.mybatisplus.druid.dynamic.datasource.config;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Configuration;

/**
 * Mapper 扫描。数据源不在这里配——由 dynamic-datasource 的 starter 按
 * {@code spring.datasource.dynamic.datasource.*} 建好后注入一个 {@code @Primary DataSource}。
 */
@Configuration
@MapperScan("org.asura.mybatisplus.druid.dynamic.datasource.infrastructure.persistence.mapper")
public class PersistenceConfig {
}
