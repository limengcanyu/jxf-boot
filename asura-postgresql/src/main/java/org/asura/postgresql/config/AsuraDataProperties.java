package org.asura.postgresql.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 数据层可调参数。
 *
 * @param pageMaxLimit     单页最大条数，超过直接截断，防止 {@code size=999999} 打满内存
 * @param defaultTenantId  请求未带租户头时使用的默认租户
 */
@ConfigurationProperties(prefix = "asura.data")
public record AsuraDataProperties(
        @DefaultValue("100") long pageMaxLimit,
        @DefaultValue("tenant_000000") String defaultTenantId) {
}