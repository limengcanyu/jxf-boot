package org.asura.redis.reactive.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory;
import org.springframework.data.redis.core.ReactiveRedisTemplate;
import org.springframework.data.redis.serializer.RedisSerializationContext;
import org.springframework.data.redis.serializer.RedisSerializer;

/**
 * 响应式 Redis 模板。
 *
 * <p>{@link RedisSerializationContext} 有 <b>四</b> 个序列化槽位：key、value、hashKey、hashValue。
 * 少了任何一个，用对应的操作就会在运行时炸——最典型的是只设 key/value、忘了 hashKey/hashValue，
 * 一调 {@code opsForHash()} 就报 {@code HashKey SerializationPair must not be null}。
 * 这个错误在编译期完全看不出来，只有真正对 Redis 发一次 HGET 才会暴露，所以四个槽位要一次设齐。</p>
 *
 * <p>这里 <b>不</b> 注册 {@code CacheManager}：{@code RedisCacheWriter} 是阻塞实现，
 * 在 WebFlux 应用里注册它等于给 event loop 埋了一个可以阻塞的入口。需要缓存请用
 * {@code ReactiveRedisCacheManager}，或者像本项目 {@code asura-redis} 那样走命令式栈。</p>
 */
@Configuration(proxyBeanMethods = false)
public class RedisReactiveConfig {

    @Bean
    public ReactiveRedisTemplate<String, Object> reactiveRedisTemplate(ReactiveRedisConnectionFactory factory) {
        RedisSerializer<String> keySerializer = RedisSerializer.string();
        // Spring Data Redis 4 的 JSON 序列化器：带类型信息，能反序列化回原始类型
        RedisSerializer<Object> valueSerializer = RedisSerializer.json();

        RedisSerializationContext<String, Object> context = RedisSerializationContext
                .<String, Object>newSerializationContext(keySerializer)
                .value(valueSerializer)
                .hashKey(keySerializer)
                .hashValue(valueSerializer)
                .build();

        return new ReactiveRedisTemplate<>(factory, context);
    }
}
