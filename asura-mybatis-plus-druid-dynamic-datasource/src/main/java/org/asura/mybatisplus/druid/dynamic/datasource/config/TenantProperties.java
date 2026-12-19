package org.asura.mybatisplus.druid.dynamic.datasource.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * 租户相关配置。
 * <p>
 * 只放"连接模板"，绝不放"由请求参数拼出来的 JDBC URL"——外部输入只用于查表，不参与构造连接串。
 * {@code primary} 必须与 {@code spring.datasource.dynamic.primary} 一致，启动时校验。
 */
@ConfigurationProperties(prefix = "asura.tenant")
public record TenantProperties(
        String header,
        String primary,
        /**
         * 进程内数据源池的总数上限，内置库占名额（三个内置库 + max-tenants = 8 时最多再开 5 个）。
         */
        int maxTenants,
        List<String> builtin,
        String urlTemplate,
        String driverClassName,
        String username,
        String password) {

    public boolean isBuiltin(String key) {
        // List.of(...).contains(null) 会抛 NPE，请求头缺失时也会走到这里
        return builtin != null && key != null && builtin.contains(key);
    }
}
