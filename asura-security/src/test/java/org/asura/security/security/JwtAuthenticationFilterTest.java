package org.asura.security.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.asura.security.config.SecurityProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetails;

/**
 * 令牌恢复上下文：只挂失败原因、不写响应。
 *
 * <p>两条纪律必须钉住：①解析失败不在这里回 401（那是 EntryPoint 的事，否则出现两套错误格式）；
 * ②无论成功与否都要继续走链，不能吞掉请求。</p>
 */
class JwtAuthenticationFilterTest {

    private static final String SECRET = "filter-test-secret-0123456789-abcdefghijklmnopqrstuvwxyz-ABCDEFGHIJKLMNOP";

    private final JwtTokenService tokenService = new JwtTokenService(new SecurityProperties(
            new SecurityProperties.Jwt("asura-filter-test", SECRET, java.time.Duration.ofMinutes(15),
                    java.time.Duration.ofSeconds(30)),
            new SecurityProperties.Cors(List.of())));

    private final JwtAuthenticationFilter filter = new JwtAuthenticationFilter(tokenService);

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("没有 Authorization 头 → 直接放行，不设置认证")
    void noHeaderPassesThrough() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        AtomicReference<Authentication> seen = new AtomicReference<>();
        AtomicBoolean chainCalled = new AtomicBoolean();

        filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> {
            chainCalled.set(true);
            seen.set(SecurityContextHolder.getContext().getAuthentication());
        });

        // 不放行就是把所有匿名请求都卡在过滤器里——这条比"没设置认证"更要命
        assertThat(chainCalled).isTrue();
        assertThat(seen.get()).isNull();
        assertThat(request.getAttribute(JwtAuthenticationFilter.AUTH_FAILURE_ATTRIBUTE)).isNull();
    }

    @Test
    @DisplayName("非 Bearer（如 Basic）→ 不解析，直接放行")
    void nonBearerSchemeIgnored() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Basic YWxpY2U6c2VjcmV0");

        filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> { });

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(request.getAttribute(JwtAuthenticationFilter.AUTH_FAILURE_ATTRIBUTE)).isNull();
    }

    @Test
    @DisplayName("有效令牌 → 设置 AuthenticatedUser，角色原样变成权限")
    void validTokenSetsAuthentication() throws Exception {
        String token = tokenService.issue("alice", List.of("ROLE_ADMIN", "ROLE_USER")).value();
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        AtomicReference<Authentication> seen = new AtomicReference<>();

        filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> seen.set(
                SecurityContextHolder.getContext().getAuthentication()));

        Authentication authentication = seen.get();
        assertThat(authentication).isNotNull();
        assertThat(authentication.getName()).isEqualTo("alice");
        assertThat(authentication.getPrincipal()).isInstanceOf(AuthenticatedUser.class);
        assertThat(authentication.getAuthorities()).extracting(Object::toString)
                .containsExactly("ROLE_ADMIN", "ROLE_USER");
        assertThat(authentication.isAuthenticated()).isTrue();
        // details 里是本次请求的 WebAuthenticationDetails：审计与 session-fixation 保护都靠它
        assertThat(authentication.getDetails()).isInstanceOf(WebAuthenticationDetails.class);
    }

    @Test
    @DisplayName("Bearer 前缀大小写不敏感（RFC 7235 要求）")
    void bearerPrefixIsCaseInsensitive() throws Exception {
        String token = tokenService.issue("alice", List.of("ROLE_USER")).value();
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.AUTHORIZATION, "bearer " + token);

        filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> { });

        assertThat(SecurityContextHolder.getContext().getAuthentication().getName()).isEqualTo("alice");
    }

    @Test
    @DisplayName("过期令牌 → 只挂 EXPIRED，不设置认证、不写响应")
    void expiredTokenRecordsFailure() throws Exception {
        // ttl 现在有启动期校验，负数签不出令牌了；手工签一个已过期的（clockSkew=0，不会被兜住）
        String token = io.jsonwebtoken.Jwts.builder()
                .issuer("asura-filter-test")
                .subject("alice")
                .id("expired")
                .issuedAt(java.util.Date.from(java.time.Instant.now().minus(java.time.Duration.ofMinutes(10))))
                .expiration(java.util.Date.from(java.time.Instant.now().minus(java.time.Duration.ofMinutes(5))))
                .claim("roles", List.of("ROLE_USER"))
                .signWith(io.jsonwebtoken.security.Keys.hmacShaKeyFor(
                        SECRET.getBytes(java.nio.charset.StandardCharsets.UTF_8)), io.jsonwebtoken.Jwts.SIG.HS512)
                .compact();

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> { });

        assertThat(request.getAttribute(JwtAuthenticationFilter.AUTH_FAILURE_ATTRIBUTE))
                .isEqualTo(AuthFailure.EXPIRED);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).isEmpty();
    }

    @Test
    @DisplayName("被篡改的令牌 → INVALID")
    void tamperedTokenRecordsInvalid() throws Exception {
        String[] parts = tokenService.issue("alice", List.of("ROLE_USER")).value().split("\\.");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + parts[0] + "." + parts[1] + "x." + parts[2]);

        filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> { });

        assertThat(request.getAttribute(JwtAuthenticationFilter.AUTH_FAILURE_ATTRIBUTE))
                .isEqualTo(AuthFailure.INVALID);
    }

    @Test
    @DisplayName("Bearer 后面是空串 → 当成无效令牌，而不是放行成匿名")
    void emptyBearerTokenIsInvalid() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer   ");

        filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> { });

        assertThat(request.getAttribute(JwtAuthenticationFilter.AUTH_FAILURE_ATTRIBUTE))
                .isEqualTo(AuthFailure.INVALID);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }
}