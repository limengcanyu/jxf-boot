package org.asura.mybatisplus.druid.dynamic.datasource.tenant;

import java.util.List;

import org.asura.mybatisplus.druid.dynamic.datasource.config.TenantProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 过滤器是租户隔离的第一道门：key 不合法/不存在要直接 404，请求结束必须清上下文。
 */
class TenantFilterTest {

    private TenantRegistry registry;
    private TenantFilter filter;
    private TenantProperties properties;

    @BeforeEach
    void setUp() {
        registry = mock(TenantRegistry.class);
        properties = new TenantProperties("X-Tenant-Id", "platform", 8, List.of("platform", "tenant_a"),
                "jdbc:mysql://127.0.0.1:3306/{tenant}", "com.mysql.cj.jdbc.Driver", "root", "x");
        filter = new TenantFilter(registry, properties);
        when(registry.primary()).thenReturn("platform");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private MockHttpServletRequest request(String uri) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
        request.setRequestURI(uri);
        return request;
    }

    @Test
    @DisplayName("请求头里的租户存在：整个链路都在那个库上，结束后恢复")
    void pushesTenantForRequestAndClearsAfterwards() throws Exception {
        when(registry.exists("tenant_a")).thenReturn(true);
        MockHttpServletRequest request = request("/api/users");
        request.addHeader("X-Tenant-Id", "tenant_a");

        filter.doFilter(request, new MockHttpServletResponse(),
                (req, res) -> assertThat(TenantContext.current()).isEqualTo("tenant_a"));

        assertThat(TenantContext.current()).isNull();
    }

    @Test
    @DisplayName("没带请求头或空白时落到 primary 库")
    void fallsBackToPrimaryWhenHeaderMissing() throws Exception {
        when(registry.exists("platform")).thenReturn(true);

        filter.doFilter(request("/api/users"), new MockHttpServletResponse(),
                (req, res) -> assertThat(TenantContext.current()).isEqualTo("platform"));

        MockHttpServletRequest blank = request("/api/users");
        blank.addHeader("X-Tenant-Id", "   ");
        filter.doFilter(blank, new MockHttpServletResponse(),
                (req, res) -> assertThat(TenantContext.current()).isEqualTo("platform"));

        assertThat(TenantContext.current()).isNull();
    }

    @Test
    @DisplayName("未知租户直接 404 problem+json，业务链路根本不执行")
    void rejectsUnknownTenantWithoutCallingChain() throws Exception {
        when(registry.exists("ghost")).thenReturn(false);
        MockHttpServletRequest request = request("/api/users");
        request.addHeader("X-Tenant-Id", "ghost");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {
            throw new AssertionError("未知租户不应该进入业务链路");
        });

        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(response.getContentType()).startsWith("application/problem+json");
        assertThat(response.getContentAsString()).contains("租户不存在").contains("ghost");
        assertThat(TenantContext.current()).isNull();
    }

    @Test
    @DisplayName("业务抛异常时上下文也要清掉，线程复用才不会串库")
    void clearsContextWhenChainThrows() {
        when(registry.exists("tenant_a")).thenReturn(true);
        MockHttpServletRequest request = request("/api/users");
        request.addHeader("X-Tenant-Id", "tenant_a");

        assertThatThrownBy(() -> filter.doFilter(request, new MockHttpServletResponse(),
                (req, res) -> {
                    throw new IllegalStateException("boom");
                })).isInstanceOf(IllegalStateException.class);

        assertThat(TenantContext.current()).isNull();
    }

    @Test
    @DisplayName("druid / actuator / favicon 不参与租户解析")
    void skipsInfrastructurePaths() throws Exception {
        for (String uri : List.of("/druid", "/druid/index.html", "/actuator", "/actuator/health", "/favicon.ico")) {
            filter.doFilter(request(uri), new MockHttpServletResponse(), (req, res) -> {
            });
        }

        verifyNoInteractions(registry);
    }

    @Test
    @DisplayName("只是前缀相似的业务路由不能被当成基础设施路径放过")
    void doesNotSkipPathsThatMerelyShareThePrefix() throws Exception {
        when(registry.exists("platform")).thenReturn(true);

        // /druidx、/actuator-admin 是业务路由：被跳过就不校验租户，查询静默落主库
        for (String uri : List.of("/druidx/api/users", "/actuator-admin/api/users")) {
            filter.doFilter(request(uri), new MockHttpServletResponse(), (req, res) -> {
            });
        }

        verify(registry, org.mockito.Mockito.times(2)).exists("platform");
    }

    @Test
    @DisplayName("普通路径正常参与解析，不调 primary() 之外的注册表方法")
    void doesNotSkipBusinessPaths() throws Exception {
        when(registry.exists("platform")).thenReturn(true);

        filter.doFilter(request("/api/tenants"), new MockHttpServletResponse(), (req, res) -> {
        });

        verify(registry, never()).isBuiltin("platform");
    }
}
