package org.asura.ai;

import org.asura.ai.config.SecurityConfig;
import org.asura.ai.security.JwtAuthenticationFilter;
import org.asura.ai.security.UserDetailsServiceImpl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.DefaultSecurityFilterChain;
import org.springframework.security.web.SecurityFilterChain;

import static org.assertj.core.api.Assertions.assertThat;
import org.mockito.Answers;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@code SecurityConfig} 三个 {@code @Bean} 方法的直接契约。
 *
 * <p>为什么单开一个不启 Spring 的测试：Spring 上下文里这三个 Bean 是被容器"取"出去的，
 * 变异测试只看到 {@code AsuraAiAgentApplicationTest} 一处覆盖，把它们改成 {@code return null}
 * 也照样绿（容器抛的是 UnsatisfiedDependency，被算成环境问题而不是断言失败）。
 * 直接调用方法本体，才能把"这个方法必须产出什么"钉住。
 */
class SecurityBeansTest {

    private final JwtAuthenticationFilter filter = new JwtAuthenticationFilter(mock(org.asura.ai.security.JwtTokenProvider.class), false);
    private final SecurityConfig config = new SecurityConfig(filter, mock(UserDetailsServiceImpl.class));

    @Test
    @DisplayName("passwordEncoder 必须是 BCrypt：返回 null 时注册与登录全 500")
    void passwordEncoderIsBcrypt() {
        PasswordEncoder encoder = config.passwordEncoder();

        assertThat(encoder).isInstanceOf(BCryptPasswordEncoder.class);
        String hash = encoder.encode("s3cret");
        assertThat(encoder.matches("s3cret", hash)).isTrue();
        assertThat(hash).isNotEqualTo("s3cret");
    }

    @Test
    @DisplayName("authenticationManager 直接来自 AuthenticationConfiguration，不能是 null")
    void authenticationManagerComesFromConfiguration() throws Exception {
        AuthenticationConfiguration configuration = mock(AuthenticationConfiguration.class);
        AuthenticationManager manager = mock(AuthenticationManager.class);
        when(configuration.getAuthenticationManager()).thenReturn(manager);

        assertThat(config.authenticationManager(configuration)).isSameAs(manager);
    }

    @Test
    @DisplayName("filterChain 返回 http.build() 的结果：返回 null 等于整条安全链消失")
    void filterChainDelegatesToHttpBuild() throws Exception {
        HttpSecurity http = mock(HttpSecurity.class, Answers.RETURNS_DEEP_STUBS);
        DefaultSecurityFilterChain expected = mock(DefaultSecurityFilterChain.class);
        when(http.build()).thenReturn(expected);

        assertThat(config.filterChain(http)).isSameAs(expected);
    }
}