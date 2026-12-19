package org.asura.security.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;
import org.asura.security.security.UserPrincipal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;

/**
 * 安全装配的三块"看得见的形状"：编码器、认证管理器、CORS。
 *
 * <p>过滤器链自身的行为（401/403、放行规则）由 {@code AuthorizationIT} 在 MockMvc 上端到端验证，
 * 这里只测能被直接调用的 bean，不重复造一个 {@code HttpSecurity}。</p>
 */
class SecurityConfigTest {

    private static final String SECRET = "0".repeat(64);

    private final SecurityConfig config = new SecurityConfig();

    private final SecurityProperties properties = new SecurityProperties(
            new SecurityProperties.Jwt("asura", SECRET, Duration.ofMinutes(15), null),
            new SecurityProperties.Cors(null));

    @Test
    @DisplayName("方法级鉴权开关必须打开（漏了 @PreAuthorize 会被静默忽略）")
    void methodSecurityEnabled() {
        assertThat(SecurityConfig.class.isAnnotationPresent(
                org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity.class))
                .isTrue();
    }

    @Test
    @DisplayName("passwordEncoder 是 BCrypt：编码带盐、可校验")
    void passwordEncoderIsBcrypt() {
        PasswordEncoder encoder = config.passwordEncoder();
        String hash = encoder.encode("secret123");

        assertThat(encoder).isInstanceOf(BCryptPasswordEncoder.class);
        assertThat(hash).startsWith("$2");
        assertThat(encoder.matches("secret123", hash)).isTrue();
        assertThat(encoder.matches("wrong", hash)).isFalse();
    }

    @Test
    @DisplayName("认证管理器：用户名密码正确 → 认证通过，权限来自用户角色")
    void authenticationManagerAuthenticates() {
        UserDetailsService userDetails = mock(UserDetailsService.class);
        PasswordEncoder encoder = config.passwordEncoder();
        when(userDetails.loadUserByUsername("alice")).thenReturn(new UserPrincipal(
                1L, "alice", encoder.encode("secret123"), List.of("ROLE_USER"), true));

        AuthenticationManager manager = config.authenticationManager(userDetails, encoder);
        Authentication authentication = manager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated("alice", "secret123"));

        assertThat(authentication.isAuthenticated()).isTrue();
        assertThat(authentication.getName()).isEqualTo("alice");
    }

    @Test
    @DisplayName("认证管理器：密码错 → BadCredentialsException（映射到 401）")
    void authenticationManagerRejectsWrongPassword() {
        UserDetailsService userDetails = mock(UserDetailsService.class);
        PasswordEncoder encoder = config.passwordEncoder();
        when(userDetails.loadUserByUsername("alice")).thenReturn(new UserPrincipal(
                1L, "alice", encoder.encode("secret123"), List.of("ROLE_USER"), true));

        AuthenticationManager manager = config.authenticationManager(userDetails, encoder);

        assertThatThrownBy(() -> manager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated("alice", "wrong")))
                .isInstanceOf(BadCredentialsException.class);
    }

    @Test
    @DisplayName("认证管理器：账号被禁用 → DisabledException（映射到 403，不是 401）")
    void authenticationManagerRejectsDisabled() {
        UserDetailsService userDetails = mock(UserDetailsService.class);
        PasswordEncoder encoder = config.passwordEncoder();
        when(userDetails.loadUserByUsername("bob")).thenReturn(new UserPrincipal(
                2L, "bob", encoder.encode("secret123"), List.of("ROLE_USER"), false));

        AuthenticationManager manager = config.authenticationManager(userDetails, encoder);

        assertThatThrownBy(() -> manager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated("bob", "secret123")))
                .isInstanceOf(DisabledException.class);
    }

    @Test
    @DisplayName("CORS 只作用于 /api/**，静态资源不挂 CORS 配置")
    void corsOnlyForApi() {
        CorsConfigurationSource source = config.corsConfigurationSource(properties);

        assertThat(source.getCorsConfiguration(new MockHttpServletRequest("GET", "/api/users"))).isNotNull();
        assertThat(source.getCorsConfiguration(new MockHttpServletRequest("GET", "/index.html"))).isNull();
    }

    @Test
    @DisplayName("CORS：带凭证 → 不能用 *，来源走配置；暴露 WWW-Authenticate 供前端读错误原因")
    void corsAllowsCredentialsWithExplicitOrigin() {
        CorsConfigurationSource source = config.corsConfigurationSource(properties);

        CorsConfiguration cors = source.getCorsConfiguration(new MockHttpServletRequest("GET", "/api/users"));

        assertThat(cors.getAllowCredentials()).isTrue();
        assertThat(cors.getAllowedOrigins()).containsExactly("http://localhost:5173").doesNotContain("*");
        assertThat(cors.getAllowedMethods()).containsExactly("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS");
        assertThat(cors.getAllowedHeaders()).contains("Authorization", "Content-Type");
        assertThat(cors.getExposedHeaders()).containsExactly("WWW-Authenticate");
        // Spring 7 的 getMaxAge 以秒返回
        assertThat(cors.getMaxAge()).isEqualTo(3600L);
    }
}