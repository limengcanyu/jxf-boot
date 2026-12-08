package org.asura.security.config;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Configuration;

/**
 * Mapper 扫描。
 * <p>
 * {@code value} 必须写本模块真实的包名。写错时应用不是"扫不到 Mapper 就跳过"，
 * 而是在注入 {@code UserAccountMapper} 时抛 {@code NoSuchBeanDefinitionException}，
 * 整个上下文起不来。
 */
@Configuration
@MapperScan("org.asura.security.persist")
public class MybatisPlusConfig {
}