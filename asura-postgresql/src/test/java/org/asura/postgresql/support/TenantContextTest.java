package org.asura.postgresql.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 纯单元测试：不需要数据库。
 */
class TenantContextTest {

    @AfterEach
    void clear() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("写入后可以读回")
    void shouldStoreAndRead() {
        TenantContext.set("tenant_x");
        assertThat(TenantContext.get()).isEqualTo("tenant_x");
        assertThat(TenantContext.require()).isEqualTo("tenant_x");
    }

    @Test
    @DisplayName("清理后读不到")
    void shouldClear() {
        TenantContext.set("tenant_x");
        TenantContext.clear();
        assertThat(TenantContext.get()).isNull();
    }

    @Test
    @DisplayName("空白租户视为缺失，避免拼出 tenant_id = '' 的查询")
    void shouldRejectBlank() {
        TenantContext.set("   ");
        assertThatThrownBy(TenantContext::require).isInstanceOf(IllegalStateException.class);
    }
}