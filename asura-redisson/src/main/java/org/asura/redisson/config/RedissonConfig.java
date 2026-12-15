package org.asura.redisson.config;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.redisson.codec.JsonJacksonCodec;
import org.redisson.config.Config;
import org.redisson.spring.starter.RedissonAutoConfigurationCustomizer;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Redisson 定制。
 *
 * <p>连接地址、密码、数据库号、超时仍由 {@code spring.data.redis.*} 决定（starter 会读取），
 * 这里只放 Redisson 特有的东西：编解码器与线程数。</p>
 *
 * <p>为什么换 codec：Redisson 默认用 Kryo，写进 Redis 的内容是二进制，出问题只能靠猜；
 * JSON 编解码可读、可用 {@code redis-cli} 核对，代价是序列化体积略大。</p>
 *
 * <p><b>必须自己给 ObjectMapper 装 JavaTimeModule</b>：{@code new JsonJacksonCodec()} 内部是裸的
 * ObjectMapper，{@code Instant}/{@code LocalDateTime} 在<b>序列化阶段</b>就抛
 * {@code InvalidDefinitionException}（更早的 Jackson 版本会写成浮点秒数，等反序列化再失败）
 * {@code InvalidDefinitionException}。同时关掉 {@code WRITE_DATES_AS_TIMESTAMPS}，让写进 Redis 的时间是人能读的字符串。</p>
 *
 * <p>注意 Redisson 这条链路用的是 Jackson 2（{@code com.fasterxml.jackson}），和本项目 Web 层的 Jackson 3
 * （{@code tools.jackson}）不是同一套，依赖别串了。</p>
 */
@Configuration
@EnableConfigurationProperties(AsuraLockProperties.class)
public class RedissonConfig {

    private static ObjectMapper objectMapper() {
        return new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }

    @Bean
    public RedissonAutoConfigurationCustomizer redissonCustomizer() {
        return config -> {
            config.setCodec(new JsonJacksonCodec(objectMapper()));
            // 业务线程数（处理命令回调）与 Netty IO 线程数，按 CPU 核数适度放大
            config.setThreads(Math.max(4, Runtime.getRuntime().availableProcessors() * 2));
            config.setNettyThreads(Math.max(4, Runtime.getRuntime().availableProcessors() * 2));
        };
    }
}