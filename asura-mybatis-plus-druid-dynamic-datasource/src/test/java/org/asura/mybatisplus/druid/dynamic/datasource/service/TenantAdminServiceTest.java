package org.asura.mybatisplus.druid.dynamic.datasource.service;

import java.util.List;
import java.util.Map;

import org.asura.mybatisplus.druid.dynamic.datasource.domain.repository.TenantUserRepository;
import org.asura.mybatisplus.druid.dynamic.datasource.service.dto.RegisterTenantCommand;
import org.asura.mybatisplus.druid.dynamic.datasource.service.dto.TenantSummary;
import org.asura.mybatisplus.druid.dynamic.datasource.tenant.TenantContext;
import org.asura.mybatisplus.druid.dynamic.datasource.tenant.TenantRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 租户运维：所有跨库统计都显式 {@code callWith}，不依赖请求线程里残留的上下文。
 */
class TenantAdminServiceTest {

    private final TenantRegistry registry = mock(TenantRegistry.class);
    private final TenantUserRepository repository = mock(TenantUserRepository.class);
    private final TenantAdminService service = new TenantAdminService(registry, repository);

    private static final TenantRegistry.PoolSnapshot SNAPSHOT =
            new TenantRegistry.PoolSnapshot(1, 2, 8, 0, 3);

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("列表逐个库统计用户数，primary / builtin 标记来自注册表")
    void listCountsEachTenantInItsOwnContext() {
        when(registry.keys()).thenReturn(List.of("platform", "tenant_a"));
        when(registry.primary()).thenReturn("platform");
        when(registry.isBuiltin("platform")).thenReturn(true);
        when(registry.metrics()).thenReturn(Map.of("platform", SNAPSHOT, "tenant_a", SNAPSHOT));
        when(repository.count()).thenAnswer(invocation -> {
            String current = TenantContext.current();
            return "platform".equals(current) ? 2L : 3L;
        });

        List<TenantSummary> summaries = service.list();

        assertThat(summaries).hasSize(2);
        assertThat(summaries.get(0).key()).isEqualTo("platform");
        assertThat(summaries.get(0).primary()).isTrue();
        assertThat(summaries.get(0).builtin()).isTrue();
        assertThat(summaries.get(0).userCount()).isEqualTo(2);
        assertThat(summaries.get(0).pool()).isEqualTo(SNAPSHOT);
        assertThat(summaries.get(1).primary()).isFalse();
        assertThat(summaries.get(1).userCount()).isEqualTo(3);
        assertThat(TenantContext.current()).isNull();
    }

    @Test
    @DisplayName("某个租户库统计失败时，列表照常返回，该租户计数为 -1")
    void listSurvivesOneBrokenTenant() {
        when(registry.keys()).thenReturn(List.of("platform", "broken_co", "tenant_a"));
        when(registry.primary()).thenReturn("platform");
        when(registry.isBuiltin("platform")).thenReturn(true);
        when(registry.metrics()).thenReturn(Map.of("platform", SNAPSHOT, "tenant_a", SNAPSHOT));
        when(repository.count()).thenAnswer(invocation -> {
            if ("broken_co".equals(TenantContext.current())) {
                throw new IllegalStateException("连接被拒绝");
            }
            return 2L;
        });

        List<TenantSummary> summaries = service.list();

        // 运维列表的唯一用途就是"看看哪个租户坏了"：它自己被一个坏租户打死，等于把观察窗口也关掉
        assertThat(summaries).hasSize(3);
        assertThat(summaries).extracting(TenantSummary::key)
                .containsExactly("platform", "broken_co", "tenant_a");
        assertThat(summaries.get(1).userCount()).isEqualTo(TenantAdminService.UNAVAILABLE_COUNT);
        assertThat(summaries.get(2).userCount()).isEqualTo(2);
        assertThat(TenantContext.current()).isNull();
    }

    @Test
    @DisplayName("开库后在新库里统计种子条数，pool 指标取注册表最新值")
    void registerReturnsSummaryOfNewTenant() {
        when(registry.metrics()).thenReturn(Map.of("fresh_co", SNAPSHOT));
        when(repository.count()).thenReturn(1L);

        TenantSummary summary = service.register(new RegisterTenantCommand("fresh_co", "新公司"));

        verify(registry).register("fresh_co", "新公司");
        assertThat(summary.key()).isEqualTo("fresh_co");
        assertThat(summary.primary()).isFalse();
        assertThat(summary.builtin()).isFalse();
        assertThat(summary.userCount()).isEqualTo(1);
        assertThat(summary.pool()).isEqualTo(SNAPSHOT);
        assertThat(TenantContext.current()).isNull();
    }

    @Test
    @DisplayName("开库成功但统计失败：把刚开的租户撤掉，不留半成品")
    void registerRollsBackWhenCountingFails() {
        when(repository.count()).thenThrow(new IllegalStateException("新库连不上"));

        assertThatThrownBy(() -> service.register(new RegisterTenantCommand("fresh_co", "新公司")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("新库连不上");

        // 不撤的话：接口 500，库里却多了一个租户，调用方重试还会撞 409
        verify(registry).remove("fresh_co");
    }

    @Test
    @DisplayName("撤销自己再失败时挂 suppressed，抛给上层的仍是统计失败")
    void rollbackFailureDoesNotMaskOriginalError() {
        IllegalStateException original = new IllegalStateException("新库连不上");
        when(repository.count()).thenThrow(original);
        doThrow(new IllegalStateException("撤不掉")).when(registry).remove("fresh_co");

        assertThatThrownBy(() -> service.register(new RegisterTenantCommand("fresh_co", "新公司")))
                .isSameAs(original);

        assertThat(original.getSuppressed()).hasSize(1);
        assertThat(original.getSuppressed()[0]).hasMessageContaining("撤不掉");
    }

    @Test
    @DisplayName("下线直接透传给注册表")
    void removeDelegates() {
        service.remove("fresh_co");

        verify(registry).remove("fresh_co");
        verify(registry, org.mockito.Mockito.never()).initializeSchemas();
    }
}
