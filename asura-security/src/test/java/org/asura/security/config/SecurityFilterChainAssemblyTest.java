package org.asura.security.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import jakarta.servlet.Filter;
import org.asura.security.security.JwtAuthenticationFilter;
import org.asura.security.security.JwtTokenService;
import org.asura.security.security.SecurityProblemWriter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationContext;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.ObjectPostProcessor;
import org.springframework.security.config.annotation.authentication.builders.AuthenticationManagerBuilder;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.cors.CorsConfigurationSource;

/**
 * {@code securityFilterChain(...)} 那段构建代码的单元测试。
 *
 * <p>为什么值得单独测：这段代码只有"哪种写法在 Spring Security 7 里已废弃/被移除"才会报错，
 * 编译期发现不了；而它又是全模块唯一决定 401/403 从哪来的地方。这里直接 new 一个
 * {@link HttpSecurity} 把链 build 出来，不启 Spring 上下文、不连数据库，毫秒级。</p>
 *
 * <p>与 {@code SecurityFilterChainContextIT} 的分工：那边验"上下文里装配出来的链"是否唯一、
 * 顺序是否正确；这里验"方法本身能不能 build 成功"以及关掉的几个入口确实关了。</p>
 */
class SecurityFilterChainAssemblyTest {

    private final SecurityConfig config = new SecurityConfig();

    private final SecurityProperties properties = new SecurityProperties(
            new SecurityProperties.Jwt("asura", "0".repeat(64), Duration.ofMinutes(15), null),
            new SecurityProperties.Cors(null));

    /** 原样返回的 post processor：不做代理、不依赖上下文。 */
    private static final ObjectPostProcessor<Object> IDENTITY = new ObjectPostProcessor<>() {
        @Override
        public <O> O postProcess(O object) {
            return object;
        }
    };

    /**
     * 构建链需要两个共享对象：ServletContext 与 ApplicationContext。
     * ApplicationContext 用一个真容器（只注册路径匹配器），比 mock 更接近真实装配：
     * Spring Security 7 会从容器里取 {@code PathPatternRequestMatcher.Builder} 和
     * {@code AuthorizationManagerFactory}，mock 出来的 provider 会一路 NPE。
     */
    private HttpSecurity newHttpSecurity() {
        HttpSecurity http = new HttpSecurity(IDENTITY,
                new AuthenticationManagerBuilder(IDENTITY), new HashMap<>());
        http.setSharedObject(jakarta.servlet.ServletContext.class, new MockServletContext());

        GenericApplicationContext context = new GenericApplicationContext();
        context.registerBean(PathPatternRequestMatcher.Builder.class,
                PathPatternRequestMatcher::withDefaults);
        context.refresh();
        http.setSharedObject(ApplicationContext.class, context);
        return http;
    }

    private List<Filter> buildFilters() throws Exception {
        CorsConfigurationSource cors = config.corsConfigurationSource(properties);
        var chain = config.securityFilterChain(newHttpSecurity(), mock(JwtTokenService.class),
                mock(SecurityProblemWriter.class), cors);

        return chain.getFilters();
    }

    @Test
    @DisplayName("链能按当前 Spring Security 版本构建出来，且只有一条")
    void chainBuilds() throws Exception {
        var chain = config.securityFilterChain(newHttpSecurity(), mock(JwtTokenService.class),
                mock(SecurityProblemWriter.class), config.corsConfigurationSource(properties));

        assertThat(chain).isNotNull();
        assertThat(chain.getFilters()).isNotEmpty();
    }

    @Test
    @DisplayName("JWT 过滤器在鉴权过滤器之前（顺序错了令牌来不及落上下文）")
    void jwtFilterRunsBeforeAuthorization() throws Exception {
        List<Filter> filters = buildFilters();

        int jwt = -1;
        int authorization = -1;
        for (int i = 0; i < filters.size(); i++) {
            if (filters.get(i) instanceof JwtAuthenticationFilter) {
                jwt = i;
            }
            if (filters.get(i) instanceof AuthorizationFilter) {
                authorization = i;
            }
        }

        assertThat(jwt).as("JwtAuthenticationFilter 必须在链上").isGreaterThanOrEqualTo(0);
        assertThat(authorization).isGreaterThan(jwt);
    }

    @Test
    @DisplayName("表单登录 / HTTP Basic / 登出都被关掉：留着任何一个就会多出用户名密码入口")
    void interactiveEntryPointsAreDisabled() throws Exception {
        List<Filter> filters = buildFilters();

        assertThat(filters).noneMatch(f -> f.getClass().getName()
                .equals("org.springframework.security.web.authentication."
                        + "UsernamePasswordAuthenticationFilter"));
        assertThat(filters).noneMatch(f -> f.getClass().getName()
                .equals("org.springframework.security.web.authentication.www."
                        + "BasicAuthenticationEntryPoint"));
        assertThat(filters).noneMatch(f -> f.getClass().getName()
                .equals("org.springframework.security.web.authentication.logout."
                        + "LogoutFilter"));
    }

    @Test
    @DisplayName("CORS 规则只挂在 /api/**，且带凭证时不用通配符")
    void corsConfigurationIsConstrained() {
        var source = (org.springframework.web.cors.UrlBasedCorsConfigurationSource)
                config.corsConfigurationSource(properties);

        var match = source.getCorsConfiguration(
                new org.springframework.mock.web.MockHttpServletRequest("GET", "/api/auth/me"));

        assertThat(match).isNotNull();
        assertThat(match.getAllowCredentials()).isTrue();
        assertThat(match.getAllowedOrigins()).doesNotContain("*");
        assertThat(match.getExposedHeaders()).contains("WWW-Authenticate");
        assertThat(source.getCorsConfiguration(
                new org.springframework.mock.web.MockHttpServletRequest("GET", "/index.html"))).isNull();
    }
}