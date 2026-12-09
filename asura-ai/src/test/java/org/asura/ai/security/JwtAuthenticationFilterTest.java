package org.asura.ai.security;

import org.junit.jupiter.api.AfterEach;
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

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    private MockHttpServletResponse run(JwtAuthenticationFilter filter, String token) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/documents");
        request.addHeader("Authorization", "Bearer " + token);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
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
    void unknownTokenIsNeverAccepted() throws Exception {
        JwtAuthenticationFilter filter = new JwtAuthenticationFilter(provider, true);

        run(filter, "not-in-whitelist");

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }
}
