package org.asura.security.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.asura.security.security.JwtAuthenticationFilter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import jakarta.servlet.Filter;
import org.asura.test.container.AbstractMySQLIntegrationTest;

/**
 * 装配起来的过滤器链是否真的按设计工作。
 *
 * <p>单测里 {@code securityFilterChain(...)} 那一段构建代码几乎无法被覆盖，也最容易装错；
 * 这里启动一次真实上下文，只断言"JWT 过滤器在正确位置""链唯一"，
 * 具体放行/拒绝规则交给 {@code AuthorizationIT} 端到端验证。</p>
 */
@SpringBootTest
class SecurityFilterChainContextIT extends AbstractMySQLIntegrationTest {

    @Autowired
    private SecurityFilterChain securityFilterChain;

    @Autowired
    private FilterChainProxy filterChainProxy;

    private static int indexOf(List<Filter> filters, Class<?> type) {
        for (int i = 0; i < filters.size(); i++) {
            if (type.isInstance(filters.get(i))) {
                return i;
            }
        }
        return -1;
    }

    @Test
    @DisplayName("JWT 过滤器存在，且在鉴权过滤器之前（否则令牌还没落进上下文就开始判权限）")
    void jwtFilterRunsBeforeAuthorizationFilter() {
        List<Filter> filters = securityFilterChain.getFilters();
        int jwt = indexOf(filters, JwtAuthenticationFilter.class);
        int authorization = indexOf(filters, AuthorizationFilter.class);

        // formLogin 关闭后 UsernamePasswordAuthenticationFilter 已不在链上，
        // addFilterBefore 仍按它的 order 插入，所以这里用 AuthorizationFilter 作为"后置锚点"
        assertThat(jwt).as("JwtAuthenticationFilter 应在链上").isGreaterThanOrEqualTo(0);
        assertThat(authorization).isGreaterThan(0);
        assertThat(jwt).isLessThan(authorization);
    }

    @Test
    @DisplayName("只有一个安全过滤链（多配一条会按顺序匹配，第二条永远不生效）")
    void singleFilterChain() {
        assertThat(filterChainProxy.getFilterChains()).hasSize(1);
    }
}