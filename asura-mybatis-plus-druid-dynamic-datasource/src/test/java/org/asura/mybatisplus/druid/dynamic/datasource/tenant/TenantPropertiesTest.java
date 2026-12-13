package org.asura.mybatisplus.druid.dynamic.datasource.tenant;

import java.util.List;

import org.asura.mybatisplus.druid.dynamic.datasource.config.TenantProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 内置库白名单是“能不能删”的唯一依据，空配置不能 NPE。
 */
class TenantPropertiesTest {

    private static TenantProperties properties(List<String> builtin) {
        return new TenantProperties("X-Tenant-Id", "platform", 8, builtin,
                "jdbc:mysql://127.0.0.1:3306/{tenant}", "com.mysql.cj.jdbc.Driver", "root", "x");
    }

    @Test
    @DisplayName("配置里声明过的 key 是内置库")
    void builtinKeysAreMatches() {
        TenantProperties properties = properties(List.of("platform", "tenant_a"));

        assertThat(properties.isBuiltin("platform")).isTrue();
        assertThat(properties.isBuiltin("tenant_a")).isTrue();
        assertThat(properties.isBuiltin("fresh_co")).isFalse();
        assertThat(properties.isBuiltin(null)).isFalse();
    }

    @Test
    @DisplayName("没配 builtin 时任何 key 都返回 false，不抛 NPE")
    void missingBuiltinListIsTreatedAsEmpty() {
        assertThat(properties(null).isBuiltin("platform")).isFalse();
    }

    @Test
    @DisplayName("连接模板只认 {tenant} 占位，账号不来自请求")
    void exposesConnectionTemplate() {
        TenantProperties properties = properties(List.of("platform"));

        assertThat(properties.urlTemplate()).contains("{tenant}");
        assertThat(properties.driverClassName()).isEqualTo("com.mysql.cj.jdbc.Driver");
        assertThat(properties.maxTenants()).isEqualTo(8);
        assertThat(properties.header()).isEqualTo("X-Tenant-Id");
        assertThat(properties.primary()).isEqualTo("platform");
        assertThat(properties.username()).isEqualTo("root");
        assertThat(properties.password()).isEqualTo("x");
    }
}
