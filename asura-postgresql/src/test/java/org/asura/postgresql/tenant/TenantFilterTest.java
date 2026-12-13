package org.asura.postgresql.tenant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import jakarta.servlet.FilterChain;
import java.util.concurrent.atomic.AtomicReference;
import org.asura.postgresql.config.AsuraDataProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * 租户过滤器：取值优先级（header → 默认租户）与<b>必定清理</b>。
 *
 * <p>清理是最容易漏的一条：线程池复用下，漏清理就等于把上一个请求的租户身份借给下一个请求。
 * 所以这里连"链里抛异常"的情况也要测。
 */
class TenantFilterTest {

    private final TenantFilter filter = new TenantFilter(new AsuraDataProperties(100, "tenant_default"));

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("有租户头 → 用头里的值")
    void usesHeader() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(TenantFilter.TENANT_HEADER, "tenant_a");
        AtomicReference<String> seen = new AtomicReference<>();

        filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> seen.set(TenantContext.get()));

        assertThat(seen.get()).isEqualTo("tenant_a");
        assertThat(TenantContext.get()).isNull();
    }

    @Test
    @DisplayName("没有租户头 → 回落默认租户")
    void fallsBackToDefault() throws Exception {
        AtomicReference<String> seen = new AtomicReference<>();

        filter.doFilter(new MockHttpServletRequest(), new MockHttpServletResponse(),
                (req, res) -> seen.set(TenantContext.get()));

        assertThat(seen.get()).isEqualTo("tenant_default");
    }

    @Test
    @DisplayName("租户头是空白字符串 → 也算没传（不能用空白当租户）")
    void blankHeaderFallsBack() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(TenantFilter.TENANT_HEADER, "   ");
        AtomicReference<String> seen = new AtomicReference<>();

        filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> seen.set(TenantContext.get()));

        assertThat(seen.get()).isEqualTo("tenant_default");
    }

    @Test
    @DisplayName("下游抛异常也要清理，不然异常请求会把租户“粘”在线程上")
    void clearsEvenWhenChainThrows() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(TenantFilter.TENANT_HEADER, "tenant_a");
        FilterChain failing = (req, res) -> {
            throw new IllegalStateException("boom");
        };

        try {
            filter.doFilter(request, new MockHttpServletResponse(), failing);
        } catch (IllegalStateException expected) {
            // 过滤器不吞异常
        }

        assertThat(TenantContext.get()).isNull();
    }

    @Test
    @DisplayName("进入过滤器前线程上已有的租户值会被覆盖（不是叠加）")
    void overwritesPreviousTenant() throws Exception {
        TenantContext.set("tenant_stale");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(TenantFilter.TENANT_HEADER, "tenant_new");
        AtomicReference<String> seen = new AtomicReference<>();

        filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> seen.set(TenantContext.get()));

        assertThat(seen.get()).isEqualTo("tenant_new");
    }

    @Test
    @DisplayName("每个请求都调一次 chain，且只调一次")
    void invokesChainOnce() throws Exception {
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(new MockHttpServletRequest(), new MockHttpServletResponse(), chain);

        verify(chain).doFilter(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }
}