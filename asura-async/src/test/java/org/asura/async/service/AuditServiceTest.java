package org.asura.async.service;

import org.asura.async.tenant.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 审计服务的直接调用。
 *
 * <p>直接 {@code new} 而不是走容器：这里测的是"方法体里到底抛不抛"，{@code @Async}
 * 是否真的异步由 `AsyncBehaviorIT` 在容器里验证。两者分开，失败时才知道是哪一层坏了。
 */
class AuditServiceTest {

    private final AuditService service = new AuditService();

    @AfterEach
    void clear() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("正常单号不抛异常")
    void normalOrderDoesNotThrow() {
        TenantContext.set("tenant-a");

        assertThatCode(() -> service.recordAccess("O-1", "查询", "rock")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("FAIL 结尾模拟落库失败：异常必须抛出来，否则 AsyncUncaughtExceptionHandler 收不到")
    void failOrderThrows() {
        assertThatThrownBy(() -> service.recordAccess("O-FAIL", "查询", "rock"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("O-FAIL");
    }
}
