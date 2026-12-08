package org.asura.security.security;

import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 从 {@code Authorization: Bearer ...} 恢复认证上下文。
 * <p>
 * 两条纪律：
 * <ul>
 *   <li>解析失败**不在这里回响应**。写 401 是 {@code AuthenticationEntryPoint} 的职责，
 *       过滤器里另写一遍 JSON 会出现两套错误格式。这里只把失败原因挂到 request 上。</li>
 *   <li>这个类**不加 {@code @Component}**。它是 {@code Filter} 的实现类，一旦成为 bean，
 *       Boot 会自动把它注册进 servlet 容器（排在 security filter chain 之后），
 *       等于多跑一遍且顺序无法控制。用一个实例、只挂进 security 链。</li>
 * </ul>
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    /** request attribute：把失败原因传给 entry point。 */
    public static final String AUTH_FAILURE_ATTRIBUTE = JwtAuthenticationFilter.class.getName() + ".failure";

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtTokenService tokenService;

    public JwtAuthenticationFilter(JwtTokenService tokenService) {
        this.tokenService = tokenService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {

        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())) {
            chain.doFilter(request, response);
            return;
        }

        String rawToken = header.substring(BEARER_PREFIX.length()).trim();
        try {
            JwtToken token = tokenService.parse(rawToken);
            var authentication = UsernamePasswordAuthenticationToken.authenticated(
                    new AuthenticatedUser(token.subject(), token.roles()),
                    null,
                    token.roles().stream().map(SimpleGrantedAuthority::new).toList());
            authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
            SecurityContextHolder.getContext().setAuthentication(authentication);
        } catch (ExpiredJwtException e) {
            request.setAttribute(AUTH_FAILURE_ATTRIBUTE, AuthFailure.EXPIRED);
        } catch (JwtException | IllegalArgumentException e) {
            request.setAttribute(AUTH_FAILURE_ATTRIBUTE, AuthFailure.INVALID);
        }

        chain.doFilter(request, response);
    }
}