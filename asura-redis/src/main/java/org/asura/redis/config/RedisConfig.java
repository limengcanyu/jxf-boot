package org.asura.redis.config;

import org.asura.redis.listener.CacheInvalidationListener;
import org.asura.redis.RedisKeys;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.cache.interceptor.LoggingCacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.data.redis.serializer.RedisSerializationContext;
import org.springframework.data.redis.serializer.RedisSerializer;

import java.util.HashMap;
import java.util.Map;

/**
 * Redis 相关基础设施：
 * <ul>
 *   <li>key 用 String 序列化（可读、可运维），value 用 JSON（不依赖 JDK 序列化，跨语言可读）</li>
 *   <li>{@link RedisCacheManager} 支持按 cache 名覆盖 TTL，key 带统一前缀</li>
 *   <li>缓存异常降级：Redis 抖动时打日志并回源，不让缓存故障打断业务</li>
 *   <li>Pub/Sub 容器：接收其它实例的缓存失效广播</li>
 * </ul>
 */
@Configuration
@EnableCaching
@EnableConfigurationProperties(AsuraRedisProperties.class)
public class RedisConfig implements CachingConfigurer {

    @Bean
    public RedisKeys redisKeys(AsuraRedisProperties properties) {
        return new RedisKeys(properties.normalizedKeyPrefix());
    }

    /**
     * 业务侧统一用这个模板：String key + JSON value。
     * 不用 Spring 默认的 {@code RedisTemplate<Object, Object>}（JDK 序列化，存进去的内容不可读、跨语言不可用）。
     */
    @Bean
    public RedisTemplate<String, Object> redisTemplate(RedisConnectionFactory factory) {
        RedisTemplate<String, Object> template = new RedisTemplate<>();
        template.setConnectionFactory(factory);
        template.setKeySerializer(RedisSerializer.string());
        template.setHashKeySerializer(RedisSerializer.string());
        // RedisSerializer.json() 是 Spring Data Redis 4 的 Jackson 3 JSON 序列化器，带类型信息，可反序列化回原对象
        RedisSerializer<Object> json = RedisSerializer.json();
        template.setValueSerializer(json);
        template.setHashValueSerializer(json);
        template.afterPropertiesSet();
        return template;
    }

    @Bean
    public RedisCacheManager redisCacheManager(RedisConnectionFactory factory, AsuraRedisProperties properties,
                                               RedisKeys keys) {
        RedisCacheConfiguration defaults = RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(properties.getDefaultTtl())
                .prefixCacheNameWith(keys.prefix() + ":cache:")
                .serializeKeysWith(RedisSerializationContext.SerializationPair
                        .fromSerializer(RedisSerializer.string()))
                .serializeValuesWith(RedisSerializationContext.SerializationPair
                        .fromSerializer(RedisSerializer.json()));

        Map<String, RedisCacheConfiguration> perCache = new HashMap<>();
        properties.getCaches().forEach((name, ttl) -> perCache.put(name, defaults.entryTtl(ttl)));

        // 必须打开 immediateWrites：Spring Data Redis 4.2 的缓存写入默认是异步的，
        // clear()/evict() 提交后台任务就返回，紧跟着的 get 还能读到旧值——@CacheEvict 之后
        // 紧接着读就会读到旧数据（本类注释里"避免读到旧值"的承诺会失效），测试里则表现为
        // 一条条"回源次数不对"的偶发红灯。缓存操作本身是单条 Redis 命令，同步写的开销可以忽略。
        RedisCacheWriter writer = RedisCacheWriter.create(factory, it -> it.immediateWrites(true));

        return RedisCacheManager.builder(writer)
                .cacheDefaults(defaults)
                .withInitialCacheConfigurations(perCache)
                .build();
    }

    /**
     * 缓存读写异常不冒泡到业务：Redis 抖动时降级为直接回源，只记日志。
     * 默认的 SimpleCacheErrorHandler 会把异常抛给调用方，接口直接 500。
     */
    @Override
    public CacheErrorHandler errorHandler() {
        return new LoggingCacheErrorHandler();
    }

    @Bean
    public RedisMessageListenerContainer cacheInvalidationContainer(RedisConnectionFactory factory,
                                                                   CacheInvalidationListener listener,
                                                                   AsuraRedisProperties properties) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(factory);
        container.addMessageListener(listener, new ChannelTopic(properties.getInvalidationChannel()));
        return container;
    }
}