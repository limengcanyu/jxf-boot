package org.asura.sse.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CORS 声明。SSE 是 GET 长连接，但如果前端用 {@code fetch} 而不是 {@code EventSource}，
 * 带自定义头就会触发预检——漏掉 OPTIONS 或 methods 里少写一个，浏览器直接拦掉请求，
 * 而且 Network 面板里看起来只是"CORS 错误"，很容易误判成后端 500。
 */
class SseConfigTest {

    @Test
    @DisplayName("整个 /api/** 都放开（含 /api/orders），方法 GET/POST/DELETE/OPTIONS，预检缓存 1 小时")
    void corsAppliesToWholeApi() {
        SseConfig config = new SseConfig(new SseProperties(null, null, 10, List.of("*")));
        InspectableCorsRegistry registry = new InspectableCorsRegistry();

        config.addCorsMappings(registry);

        Map<String, CorsConfiguration> configurations = registry.configurations();
        // 只映射 /api/events/** 时：跨域页面能收到推送，但点"改状态"按钮调 POST /api/orders/x/status
        // 不带任何 Access-Control-* 头，浏览器直接拦——收得通、发不出去。
        assertThat(configurations).containsOnlyKeys("/api/**");

        CorsConfiguration cors = configurations.get("/api/**");
        assertThat(cors.getAllowedOrigins()).containsExactly("*");
        assertThat(cors.getAllowedMethods()).containsExactlyInAnyOrder("GET", "POST", "DELETE", "OPTIONS");
        assertThat(cors.getAllowedHeaders()).containsExactly("*");
        assertThat(cors.getMaxAge()).isEqualTo(3600L);
    }

    @Test
    @DisplayName("来源取配置值，多个来源原样透传")
    void allowedOriginsComeFromProperties() {
        SseConfig config = new SseConfig(new SseProperties(Duration.ofMinutes(1), Duration.ofSeconds(10), 10,
                List.of("https://admin.example", "https://app.example")));
        InspectableCorsRegistry registry = new InspectableCorsRegistry();

        config.addCorsMappings(registry);

        assertThat(registry.configurations().get("/api/**").getAllowedOrigins())
                .containsExactly("https://admin.example", "https://app.example");
    }

    /** {@code getCorsConfigurations()} 是 protected，测试里开个口子取出来。 */
    static class InspectableCorsRegistry extends CorsRegistry {

        Map<String, CorsConfiguration> configurations() {
            return getCorsConfigurations();
        }
    }
}