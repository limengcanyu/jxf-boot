package org.asura.redisson.config;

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
 */
@Configuration
@EnableConfigurationProperties(AsuraLockProperties.class)
public class RedissonConfig {

    @Bean
    public RedissonAutoConfigurationCustomizer redissonCustomizer() {
        return config -> {
            config.setCodec(new JsonJacksonCodec());
            // 业务线程数（处理命令回调）与 Netty IO 线程数，按 CPU 核数适度放大
            config.setThreads(Math.max(4, Runtime.getRuntime().availableProcessors() * 2));
            config.setNettyThreads(Math.max(4, Runtime.getRuntime().availableProcessors() * 2));
        };
    }
}