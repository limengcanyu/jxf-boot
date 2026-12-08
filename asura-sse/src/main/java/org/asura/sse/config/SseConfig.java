package org.asura.sse.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 跨域。
 * <p>
 * 允许来源由 {@code sse.allowed-origins} 控制。演示默认 {@code *}，但要注意两点：
 * {@code *} 与非简单请求的凭证（cookie）不能共存，浏览器会直接拒绝；生产环境务必写具体域名。
 * <p>
 * SSE 是 GET + 长连接，<b>不需要</b>额外的 CORS 配置项，但预检（OPTIONS）仍要放行，
 * 前端如果用 {@code fetch} 而不是 {@code EventSource}，会带自定义头触发预检。
 */
@Configuration
@EnableConfigurationProperties(SseProperties.class)
public class SseConfig implements WebMvcConfigurer {

    private final SseProperties properties;

    public SseConfig(SseProperties properties) {
        this.properties = properties;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/events/**")
                .allowedOrigins(properties.allowedOrigins().toArray(String[]::new))
                .allowedMethods("GET", "POST", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .maxAge(3600);
    }
}