package org.asura.elasticsearch.config;

import co.elastic.clients.json.JsonpMapper;
import co.elastic.clients.json.jackson.Jackson3JsonpMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 让 ES 客户端用 Jackson 3，和 HTTP 层同一套。
 *
 * <p>Boot 4.2 的 {@code ElasticsearchClientConfigurations} 只会挑 {@code JacksonJsonpMapper}（Jackson 2）、
 * JSON-B 或 Simple 三种，没有 Jackson 3 选项——它按 classpath 里"有哪个类"决定，不读配置属性。
 * 所以我们自己声明一个 {@link JsonpMapper} bean：Boot 的那几个内部配置都带 {@code @ConditionalOnMissingBean}，
 * 用户配置先于自动配置生效，声明了就不会再建 Jackson 2 的那个。</p>
 *
 * <p>为什么值得换：{@code JacksonJsonpMapper} 内部是**另一套** Jackson 2 {@code ObjectMapper}，
 * 默认值也和 HTTP 层不同（比如未知字段在 2 里默认报错、在 3 里默认忽略）。同一个进程两套 JSON 栈，
 * 排查"为什么 HTTP 返回的字段在 ES 里丢了"会非常费劲。换掉之后整个应用只剩 Jackson 3 一套行为。</p>
 *
 * <p>注意这不会让 Jackson 2 从 classpath 消失：{@code elasticsearch-java} 的 pom 自己依赖
 * {@code com.fasterxml.jackson.core:jackson-databind}（runtime），排除不掉。这里换的是"运行时到底用哪套"。</p>
 */
@Configuration(proxyBeanMethods = false)
public class ElasticsearchJsonMapperConfig {

    @Bean
    @ConditionalOnMissingBean(JsonpMapper.class)
    public JsonpMapper jsonpMapper() {
        return new Jackson3JsonpMapper();
    }
}