package org.asura.graphql.config;

import java.util.Arrays;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * {@code /graphql} 的跨域配置。
 *
 * <p>默认情况下这个端点一个 {@code Access-Control-*} 头都不回：curl 手测一切正常（200 + 正确 JSON），
 * 但前端跑在 {@code localhost:5173}、后端跑在 {@code localhost:8100} 时，浏览器发出的
 * {@code POST /graphql} 会被自己的同源策略拦掉，控制台只有一行
 * "has been blocked by CORS policy"——服务端日志干干净净，看日志找不到任何问题。
 *
 * <p>只放开 {@code /graphql} 而不是整个 {@code /**}：GraphiQL 调试页同源加载、Actuator 也不该对外，
 * 把整站放开等于顺带把这些端点也暴露给任意站点。
 *
 * <p>默认值 {@code *}：这个模块是演示/学习用的独立服务，没有 Cookie 会话，也不开
 * {@code allowCredentials}（开了之后规范上不允许再用 {@code *}）。真要收紧时把 yml 里的
 * {@code asura.graphql.cors.allowed-origins} 改成逗号分隔的具体来源即可，不用改代码。
 */
@Configuration(proxyBeanMethods = false)
public class GraphQlCorsConfig implements WebMvcConfigurer {

    private final String allowedOrigins;

    public GraphQlCorsConfig(@Value("${asura.graphql.cors.allowed-origins:*}") String allowedOrigins) {
        this.allowedOrigins = allowedOrigins;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/graphql")
                .allowedOriginPatterns(parseOrigins(allowedOrigins))
                // 只允许 POST：GraphQL over HTTP 的查询与变更都是 POST，GET 在这个端点本来就是 405
                .allowedMethods("POST", "OPTIONS")
                .allowedHeaders("*")
                .maxAge(3600);
    }

    /** 逗号分隔 → 数组；空串或全是空白时退回 {@code *}，避免配成空数组后所有跨域请求静默失败。 */
    static String[] parseOrigins(String raw) {
        String[] patterns = raw == null
                ? new String[0]
                : Arrays.stream(raw.split(","))
                        .map(String::trim)
                        .filter(origin -> !origin.isEmpty())
                        .toArray(String[]::new);
        return patterns.length == 0 ? new String[] {"*"} : patterns;
    }
}