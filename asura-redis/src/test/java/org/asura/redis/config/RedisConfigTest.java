package org.asura.redis.config;

import org.asura.redis.RedisKeys;
import org.asura.redis.listener.CacheInvalidationListener;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.cache.CacheManager;
import org.springframework.cache.interceptor.LoggingCacheErrorHandler;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.data.redis.serializer.StringRedisSerializer;

import java.time.Duration;
import java.util.Collection;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * 基础设施装配。
 *
 * <p>这里不连 Redis，只断言"装配出来的对象对不对"：序列化器、按 cache 名覆盖的 TTL、
 * 降级用的 errorHandler、监听器有没有挂到正确的频道。这些错了启动一切正常，
 * 直到写进 Redis 的是不可读的二进制、或 @CacheEvict 之后仍读到旧值。
 */
class RedisConfigTest {

    private final RedisConfig config = new RedisConfig();

    private final RedisConnectionFactory factory = mock(RedisConnectionFactory.class);

    private static AsuraRedisProperties properties() {
        AsuraRedisProperties properties = new AsuraRedisProperties();
        properties.setCaches(java.util.Map.of("order", Duration.ofMinutes(10)));
        return properties;
    }

    @Test
    @DisplayName("RedisKeys 用规范化后的前缀，配置成 ::asura: 不会拼出双冒号 key")
    void redisKeysUsesNormalizedPrefix() {
        AsuraRedisProperties properties = properties();
        properties.setKeyPrefix("::asura:");

        RedisKeys keys = config.redisKeys(properties);

        assertThat(keys.prefix()).isEqualTo("asura");
        assertThat(keys.value("order", "1")).isEqualTo("asura:order:1");
    }

    @Test
    @DisplayName("模板 key 用字符串、value 用 JSON——否则 redis-cli 里看到的是二进制")
    void templateUsesReadableSerializers() {
        RedisTemplate<String, Object> template = config.redisTemplate(factory);

        assertThat(template.getConnectionFactory()).isSameAs(factory);
        assertThat(template.getKeySerializer()).isInstanceOf(StringRedisSerializer.class);
        assertThat(template.getHashKeySerializer()).isInstanceOf(StringRedisSerializer.class);
        assertThat(template.getValueSerializer()).isNotNull();
        // 只断言 isNotNull 是不够的：删掉 setHashValueSerializer 后，afterPropertiesSet()
        // 会用 defaultSerializer（JDK 序列化）把它填上，同样是非 null——Hash 操作写进去就是二进制
        assertThat(template.getHashValueSerializer().getClass().getSimpleName()).contains("Json");
        // afterPropertiesSet() 不调用时模板是「半初始化」状态：defaultSerializer 还是 null，
        // 一旦有人 getDefaultSerializer() 或做跨类型操作就是 NPE
        assertThat(template.getDefaultSerializer()).isNotNull();
        assertThat(template.isEnableDefaultSerializer()).isTrue();
        assertThat(template.getValueSerializer().getClass().getSimpleName()).contains("Json");
    }

    @Test
    @DisplayName("缓存管理器：默认 TTL 与按 cache 名覆盖都生效，key 带统一前缀")
    void cacheManagerAppliesTtlAndPrefix() {
        AsuraRedisProperties properties = properties();
        properties.setDefaultTtl(Duration.ofMinutes(30));

        RedisCacheManager manager = config.redisCacheManager(factory, properties, config.redisKeys(properties));

        // Spring Data Redis 4 去掉了 getCacheConfiguration(name)，只能从整体配置表里取
        // cache 名是懒注册的（getCacheNames() 在首次访问前为空），所以这里直接取；
        // 每个 cache 的 TTL 由 OrderCacheIT 在真 Redis 上验（过期与否只有在 Redis 里才看得见）
        assertThat(manager.getCache("order")).isNotNull();
        // 没配置的 cache 也走默认配置建出来，而不是返回 null 让 @Cacheable 直接 NPE
        assertThat(manager.getCache("other")).isNotNull();
        // 按 cache 名覆盖的 TTL 必须真的落进配置表：把 properties.getCaches() 的 forEach 删掉后，
        // 上面两条（cache 建得出来）照样过，只有 TTL 会被悄悄换成默认值
        properties.setCaches(Map.of("orders", Duration.ofMinutes(5)));
        RedisCacheManager withOverride = config.redisCacheManager(factory, properties,
                config.redisKeys(properties));
        // 手工 builder 构造的 manager 不会自动初始化（Spring 容器走 afterPropertiesSet），
        // 不显式 initializeCaches() 时 initial 配置根本没被装载，getCache 全落到默认配置上
        withOverride.initializeCaches();
        Map<String, org.springframework.data.redis.cache.RedisCacheConfiguration> confs =
                withOverride.getCacheConfigurations();
        assertThat(ttlOf(confs.get("orders"))).isEqualTo(Duration.ofMinutes(5));
        // 没配的 cache 走默认 TTL
        org.springframework.data.redis.cache.RedisCache other =
                (org.springframework.data.redis.cache.RedisCache) withOverride.getCache("other");
        assertThat(ttlOf(other.getCacheConfiguration())).isEqualTo(Duration.ofMinutes(30));
    }

    @Test
    @DisplayName("缓存异常降级：errorHandler 必须吞掉异常只打日志，不能把 Redis 抖动变成接口 500")
    void errorHandlerDegradesInsteadOfThrowing() {
        assertThat(config.errorHandler()).isInstanceOf(LoggingCacheErrorHandler.class);
    }

    @Test
    @DisplayName("失效监听容器挂在配置的频道上")
    void listenerContainerUsesConfiguredChannel() {
        AsuraRedisProperties properties = properties();
        properties.setInvalidationChannel("chan-x");
        CacheInvalidationListener listener = new CacheInvalidationListener(mock(CacheManager.class));

        RedisMessageListenerContainer container =
                config.cacheInvalidationContainer(factory, listener, properties);

        // 未 initialize() 时容器不启动，也不会去连 Redis；这里只验装配（工厂被设置、加了监听）
        assertThat(container.getConnectionFactory()).isSameAs(factory);
        assertThat(container.isRunning()).isFalse();
        assertThat(container.isActive()).isFalse();
        // 「加了监听」不能靠注释保证：删掉 addMessageListener 后容器照样建得出来、照样不运行
        @SuppressWarnings("unchecked")
        Map<Object, Collection<?>> listeners =
                (Map<Object, Collection<?>>) org.springframework.test.util.ReflectionTestUtils
                        .getField(container, "listenerTopics");
        assertThat(listeners).containsKey(listener);
        assertThat(listeners.get(listener)).extracting(Object::toString)
                .anyMatch(topic -> topic.contains("chan-x"));
    }

    /** Spring Data Redis 4 的 TTL 收在 TtlFunction 里，对某个 key 求值才是最终 TTL。 */
    private static Duration ttlOf(org.springframework.data.redis.cache.RedisCacheConfiguration conf) {
        return conf.getTtlFunction().getTimeToLive("orders", null);
    }
}
