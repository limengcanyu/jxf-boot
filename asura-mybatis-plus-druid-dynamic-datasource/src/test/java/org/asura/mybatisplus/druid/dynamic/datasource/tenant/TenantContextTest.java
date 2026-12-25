package org.asura.mybatisplus.druid.dynamic.datasource.tenant;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 纯单元测试：{@link TenantContext} 是静态线程变量，不需要 Spring 也能验证进出成对。
 */
class TenantContextTest {

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void currentIsNullBeforeAnyPush() {
        assertThat(TenantContext.current()).isNull();
    }

    @Test
    void nestedPushFallsBackToOuterKeyAfterPoll() {
        TenantContext.push("tenant_a");
        TenantContext.push("tenant_b");

        assertThat(TenantContext.current()).isEqualTo("tenant_b");

        TenantContext.poll();
        assertThat(TenantContext.current()).isEqualTo("tenant_a");

        TenantContext.poll();
        assertThat(TenantContext.current()).isNull();
    }

    @Test
    void callWithRestoresPreviousKey() {
        TenantContext.push("tenant_a");

        String seen = TenantContext.callWith("tenant_b", TenantContext::current);

        assertThat(seen).isEqualTo("tenant_b");
        assertThat(TenantContext.current()).isEqualTo("tenant_a");
    }

    @Test
    void callWithRestoresKeyEvenWhenActionThrows() {
        TenantContext.push("tenant_a");

        assertThatThrownBy(() -> TenantContext.callWith("tenant_b", () -> {
            throw new IllegalStateException("boom");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(TenantContext.current()).isEqualTo("tenant_a");
    }

    @Test
    void runWithRestoresKeyForRunnable() {
        java.util.concurrent.atomic.AtomicBoolean ran = new java.util.concurrent.atomic.AtomicBoolean();

        TenantContext.runWith("tenant_b", () -> {
            ran.set(true);
            assertThat(TenantContext.current()).isEqualTo("tenant_b");
        });

        // Runnable 没被执行时 current() 断言根本不会跑，方法"看起来"还是绿的
        assertThat(ran).isTrue();

        assertThat(TenantContext.current()).isNull();
    }
}
