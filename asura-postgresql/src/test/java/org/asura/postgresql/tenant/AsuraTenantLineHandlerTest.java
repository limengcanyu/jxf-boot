package org.asura.postgresql.tenant;

import static org.assertj.core.api.Assertions.assertThat;

import net.sf.jsqlparser.expression.StringValue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 租户条件注入器：值必须随请求变，不能是写死的常量。
 */
class AsuraTenantLineHandlerTest {

    private final AsuraTenantLineHandler handler = new AsuraTenantLineHandler("tenant_default");

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("有上下文 → 注入上下文里的租户，而不是默认值")
    void usesContextTenant() {
        TenantContext.set("tenant_b");

        assertThat(((StringValue) handler.getTenantId()).getValue()).isEqualTo("tenant_b");
    }

    @Test
    @DisplayName("无上下文/空白上下文 → 默认租户")
    void fallsBackToDefault() {
        assertThat(((StringValue) handler.getTenantId()).getValue()).isEqualTo("tenant_default");

        TenantContext.set("  ");
        assertThat(((StringValue) handler.getTenantId()).getValue()).isEqualTo("tenant_default");
    }

    @Test
    @DisplayName("租户列名固定为 tenant_id")
    void tenantColumn() {
        assertThat(handler.getTenantIdColumn()).isEqualTo("tenant_id");
    }

    @Test
    @DisplayName("只忽略 flyway 迁移表，且大小写不敏感；业务表一律注入")
    void ignoresOnlyFlywayTable() {
        assertThat(handler.ignoreTable("flyway_schema_history")).isTrue();
        assertThat(handler.ignoreTable("FLYWAY_SCHEMA_HISTORY")).isTrue();

        assertThat(handler.ignoreTable("company")).isFalse();
        assertThat(handler.ignoreTable("employee")).isFalse();
        // 名字相近但不是同一张表，仍要注入
        assertThat(handler.ignoreTable("flyway_schema_history_2")).isFalse();
    }
}