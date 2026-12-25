package org.asura.ai.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * 测试 Token 白名单的开关行为。
 *
 * <p>这几个 token 是硬编码字符串，一旦无条件生效，知道字符串的人就能拿到 ROLE_USER；
 * 所以默认必须是关的，只允许显式打开。
 */
class JwtAuthenticationFilterTest {

    private final JwtTokenProvider provider = mock(JwtTokenProvider.class);

    /** 上一次 run() 用的过滤器链：用来判断"到底放行了没有" */
    private MockFilterChain lastChain;

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
        lastChain = null;
    }

    private MockHttpServletResponse run(JwtAuthenticationFilter filter, String token) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/documents");
        request.addHeader("Authorization", "Bearer " + token);
        MockHttpServletResponse response = new MockHttpServletResponse();
        lastChain = new MockFilterChain();
        filter.doFilter(request, response, lastChain);
        return response;
    }

    @Test
    void testTokenIsRejectedWhenSwitchIsOff() throws Exception {
        JwtAuthenticationFilter filter = new JwtAuthenticationFilter(provider, false);

        MockHttpServletResponse response = run(filter, "asura-ai-test-token");

        // 开关关闭时它就是个普通 token，交给 JwtTokenProvider 校验（mock 返回 false）→ 401
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).contains("Token无效");
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void testTokenIsAcceptedWhenSwitchIsOn() throws Exception {
        JwtAuthenticationFilter filter = new JwtAuthenticationFilter(provider, true);

        run(filter, "test-token-123");

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication().getName()).isEqualTo("testuser");
    }

    @Test
    @DisplayName("测试 Token 分支必须带上请求明细并放行：details 丢了审计就查不到来源 IP")
    void testTokenBranchSetsDetailsAndContinuesChain() throws Exception {
        JwtAuthenticationFilter filter = new JwtAuthenticationFilter(provider, true);

        run(filter, "asura-ai-test-token");

        assertThat(SecurityContextHolder.getContext().getAuthentication().getDetails())
                .isInstanceOf(org.springframework.security.web.authentication.WebAuthenticationDetails.class);
        assertThat(lastChain.getRequest())
                .as("不放行就 200 但业务代码根本没跑——前端看到空响应")
                .isNotNull();
    }

    @Test
    @DisplayName("正常 token 分支同样要带 details，否则登录审计里永远是匿名")
    void validTokenBranchSetsDetails() throws Exception {
        org.mockito.Mockito.when(provider.validateToken("good-token")).thenReturn(true);
        org.mockito.Mockito.when(provider.getUsernameFromToken("good-token")).thenReturn("alice");
        org.mockito.Mockito.when(provider.getRoleFromToken("good-token")).thenReturn("ADMIN");
        JwtAuthenticationFilter filter = new JwtAuthenticationFilter(provider, false);

        run(filter, "good-token");

        assertThat(SecurityContextHolder.getContext().getAuthentication().getDetails())
                .isInstanceOf(org.springframework.security.web.authentication.WebAuthenticationDetails.class);
    }

    @Test
    void unknownTokenIsNeverAccepted() throws Exception {
        JwtAuthenticationFilter filter = new JwtAuthenticationFilter(provider, true);

        run(filter, "not-in-whitelist");

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    @DisplayName("已注销的 token：401 且提示重新登录（不是笼统的 Token 无效）")
    void invalidatedTokenIsRejectedWithLogoutHint() throws Exception {
        JwtAuthenticationFilter filter = new JwtAuthenticationFilter(provider, false);
        org.asura.ai.service.impl.AuthServiceImpl service =
                new org.asura.ai.service.impl.AuthServiceImpl();
        JwtTokenProvider realProvider = mock(JwtTokenProvider.class);
        org.mockito.Mockito.when(realProvider.getExpirationMillis("logged-out-token"))
                .thenReturn(System.currentTimeMillis() + 60_000L);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "tokenProvider", realProvider);
        service.logout("logged-out-token");

        MockHttpServletResponse response = run(filter, "logged-out-token");

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).contains("用户已退出登录");
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    @DisplayName("有效 token：把用户名与 ROLE_ 前缀写进上下文")
    void validTokenPopulatesAuthorities() throws Exception {
        org.mockito.Mockito.when(provider.validateToken("good-token")).thenReturn(true);
        org.mockito.Mockito.when(provider.getUsernameFromToken("good-token")).thenReturn("alice");
        org.mockito.Mockito.when(provider.getRoleFromToken("good-token")).thenReturn("ADMIN");
        JwtAuthenticationFilter filter = new JwtAuthenticationFilter(provider, false);

        run(filter, "good-token");

        var authentication = SecurityContextHolder.getContext().getAuthentication();
        assertThat(authentication).isNotNull();
        assertThat(authentication.getName()).isEqualTo("alice");
        // 角色存的是 ADMIN，权限必须补上 ROLE_ 前缀，否则 hasRole('ADMIN') 永远不成立
        assertThat(authentication.getAuthorities())
                .extracting(Object::toString).containsExactly("ROLE_ADMIN");
    }

    @Test
    @DisplayName("校验过程抛异常：兜底 401，不让异常穿透到容器")
    void providerFailureIsTranslatedTo401() throws Exception {
        org.mockito.Mockito.when(provider.validateToken("boom")).thenThrow(new IllegalStateException("boom"));
        JwtAuthenticationFilter filter = new JwtAuthenticationFilter(provider, false);

        MockHttpServletResponse response = run(filter, "boom");

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).contains("认证失败");
    }

    @Test
    @DisplayName("登录/注册路径直接放行，不进 token 解析")
    void authEndpointsAreSkipped() throws Exception {
        JwtAuthenticationFilter filter = new JwtAuthenticationFilter(provider, false);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/login");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(200);
        org.mockito.Mockito.verifyNoInteractions(provider);
    }

    @Test
    @DisplayName("只看前缀会误放行：/api/auth/login-anything 必须照常走 token 校验")
    void authPrefixDoesNotBlanketSkip() throws Exception {
        JwtAuthenticationFilter filter = new JwtAuthenticationFilter(provider, false);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/login-as-admin");
        request.addHeader("Authorization", "Bearer whatever");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        // 白名单是精确匹配，所以这条路径不会被跳过：token 无效 → 401
        assertThat(response.getStatus()).isEqualTo(401);
        org.mockito.Mockito.verify(provider).validateToken("whatever");
    }

    @Test
    @DisplayName("Authorization 头没有 Bearer 前缀时视为无 token，不拿去解析")
    void nonBearerHeaderIsIgnored() throws Exception {
        JwtAuthenticationFilter filter = new JwtAuthenticationFilter(provider, false);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/documents");
        request.addHeader("Authorization", "Basic dXNlcjpwYXNz");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(200);
        org.mockito.Mockito.verifyNoInteractions(provider);
    }

    @Test
    @DisplayName("没有 Authorization 头时不在这里 401：放过，交给 Security 的规则判断")
    void missingHeaderFallsThroughToSecurityRules() throws Exception {
        JwtAuthenticationFilter filter = new JwtAuthenticationFilter(provider, false);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/actuator/health");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    @DisplayName("开关打开时启动阶段要打警告（否则没人知道白名单生效了）")
    void warnsWhenSwitchIsOn() {
        var logger = (ch.qos.logback.classic.Logger)
                org.slf4j.LoggerFactory.getLogger(JwtAuthenticationFilter.class);
        var logs = new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();
        logs.start();
        logger.addAppender(logs);
        try {
            new JwtAuthenticationFilter(provider, true).warnIfTestTokenEnabled();
            assertThat(logs.list).extracting(ch.qos.logback.classic.spi.ILoggingEvent::getFormattedMessage)
                    .as("开关打开却不打警告，等于万能 key 静默上线")
                    .anySatisfy(message -> assertThat(message).contains("测试Token白名单已开启"));

            logs.list.clear();
            new JwtAuthenticationFilter(provider, false).warnIfTestTokenEnabled();
            assertThat(logs.list).as("默认配置（关闭）不该吓人").isEmpty();
        } finally {
            logger.detachAppender(logs);
        }
    }
}
