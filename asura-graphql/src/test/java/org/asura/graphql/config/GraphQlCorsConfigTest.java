package org.asura.graphql.config;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 跨域配置。
 *
 * <p>断言落在 {@link CorsRegistry#getCorsConfigurations()} 上而不是"调用不抛异常"：
 * 这里要保证的是"路径是 /graphql、方法里有 POST、来源默认放开"，不是一个能跑完的空壳。
 */
class GraphQlCorsConfigTest {

    @Test
    @DisplayName("只映射 /graphql，方法为 POST + OPTIONS，默认来源不限制")
    void mapsOnlyGraphQlEndpoint() {
        ExposedRegistry registry = new ExposedRegistry();

        new GraphQlCorsConfig("*").addCorsMappings(registry);

        assertThat(registry.configs()).containsOnlyKeys("/graphql");
        CorsConfiguration config = registry.configs().get("/graphql");
        assertThat(config.getAllowedMethods()).containsExactly("POST", "OPTIONS");
        assertThat(config.getAllowedOriginPatterns()).containsExactly("*");
        assertThat(config.getAllowedHeaders()).containsExactly("*");
        assertThat(config.getMaxAge()).isEqualTo(3600L);
        // 默认不开 credentials：开了之后规范不允许 allowedOriginPatterns 用 *，浏览器会静默拒绝
        assertThat(config.getAllowCredentials()).isNull();
    }

    /** {@code getCorsConfigurations()} 是 protected：只能从子类里读出来断言。 */
    private static final class ExposedRegistry extends CorsRegistry {

        Map<String, CorsConfiguration> configs() {
            return getCorsConfigurations();
        }
    }

    @Test
    @DisplayName("多个来源按逗号拆分并去空格，前端 dev server 换端口时只改配置")
    void parsesCommaSeparatedOrigins() {
        assertThat(GraphQlCorsConfig.parseOrigins("http://localhost:5173, https://admin.example.com"))
                .containsExactly("http://localhost:5173", "https://admin.example.com");
    }

    @Test
    @DisplayName("空串、纯空白、null 都退回 *：配成空数组会让跨域请求全部静默失败")
    void fallsBackToWildcard() {
        assertThat(GraphQlCorsConfig.parseOrigins(" , ")).containsExactly("*");
        assertThat(GraphQlCorsConfig.parseOrigins(null)).containsExactly("*");
    }
}