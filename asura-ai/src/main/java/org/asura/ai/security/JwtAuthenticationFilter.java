package org.asura.ai.security;

import jakarta.annotation.PostConstruct;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.asura.ai.service.impl.AuthServiceImpl;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

/**
 * JWT认证过滤器
 */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger logger = LoggerFactory.getLogger(JwtAuthenticationFilter.class);

    /**
     * 测试Token白名单。
     *
     * <p>这几个值是硬编码的，任何知道字符串的人都能凭它拿到 ROLE_USER，所以默认关闭，
     * 只在本地联调时用 {@code asura.ai.security.test-token-enabled=true} 打开。
     * 之前是无条件生效的，等于给生产环境留了一把万能钥匙。
     */
    private static final List<String> TEST_TOKENS = List.of(
            "asura-ai-test-token",
            "test-token-123",
            "qa-test-token"
    );

    private final JwtTokenProvider tokenProvider;

    private final boolean testTokenEnabled;

    public JwtAuthenticationFilter(JwtTokenProvider tokenProvider,
                                   @Value("${asura.ai.security.test-token-enabled:false}") boolean testTokenEnabled) {
        this.tokenProvider = tokenProvider;
        this.testTokenEnabled = testTokenEnabled;
    }

    @PostConstruct
    void warnIfTestTokenEnabled() {
        if (testTokenEnabled) {
            logger.warn("测试Token白名单已开启，仅限本地联调使用，切勿带到线上");
        }
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String requestUri = request.getRequestURI();

        // 跳过不需要认证的路径。用 equals 而不是 startsWith："/api/auth/login" 前缀能匹配
        // "/api/auth/login-as-admin" 这类将来可能出现的路径，等于给白名单悄悄开了个口子；
        // 真正的放行规则在 SecurityConfig 的 permitAll 里，这里只是省掉一次无意义的 token 解析。
        if ("/api/auth/register".equals(requestUri) || "/api/auth/login".equals(requestUri)) {
            filterChain.doFilter(request, response);
            return;
        }

        try {
            String jwt = getJwtFromRequest(request);

            if (StringUtils.hasText(jwt)) {
                // 检查是否是测试Token
                if (isTestToken(jwt)) {
                    logger.info("使用测试Token访问，用户: testuser");
                    UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                            "testuser", null, Collections.singletonList(new SimpleGrantedAuthority("ROLE_USER")));
                    authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                    filterChain.doFilter(request, response);
                    return;
                }

                // 检查token是否已注销
                if (AuthServiceImpl.isTokenInvalidated(jwt)) {
                    logger.warn("Token已失效，用户已退出登录");
                    sendErrorResponse(response, HttpServletResponse.SC_UNAUTHORIZED, "用户已退出登录，请重新登录");
                    return;
                } else if (tokenProvider.validateToken(jwt)) {
                    String username = tokenProvider.getUsernameFromToken(jwt);
                    String role = tokenProvider.getRoleFromToken(jwt);

                    UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                            username, null, Collections.singletonList(new SimpleGrantedAuthority("ROLE_" + role)));
                    authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));

                    SecurityContextHolder.getContext().setAuthentication(authentication);
                } else {
                    sendErrorResponse(response, HttpServletResponse.SC_UNAUTHORIZED, "Token无效，请重新登录");
                    return;
                }
            }
            // 没有 token 时不再在这里直接 401：交给 Security 的 authorizeHttpRequests 决定。
            // 原来这里抢先返回 401，导致 permitAll() 完全失效（/actuator/health 永远是 401，
            // 所以每个不需要认证的路径都得在这个 filter 里再写一遍白名单）。
        } catch (Exception ex) {
            logger.error("Could not set user authentication in security context", ex);
            sendErrorResponse(response, HttpServletResponse.SC_UNAUTHORIZED, "认证失败，请重新登录");
            return;
        }

        filterChain.doFilter(request, response);
    }

    /**
     * 检查是否是测试Token
     */
    private boolean isTestToken(String token) {
        return testTokenEnabled && TEST_TOKENS.contains(token);
    }

    private void sendErrorResponse(HttpServletResponse response, int statusCode, String message) throws IOException {
        response.setStatus(statusCode);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"error\":\"" + message + "\",\"status\":" + statusCode + "}");
    }

    private String getJwtFromRequest(HttpServletRequest request) {
        String bearerToken = request.getHeader("Authorization");
        if (StringUtils.hasText(bearerToken) && bearerToken.startsWith("Bearer ")) {
            return bearerToken.substring(7);
        }
        return null;
    }
}