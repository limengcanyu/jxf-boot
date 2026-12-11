package org.asura.caffeine.config;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.cache.support.SimpleCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 按配置逐个构建缓存，交给 {@code SimpleCacheManager} 统一管理。
 *
 * <p>不用 {@code CaffeineCacheManager} 的默认行为：它给所有缓存空间套同一个策略，
 * 而实际业务里用户缓存和字典缓存的容量、过期时间完全不一样。
 */
@Slf4j
@EnableCaching
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(CaffeineCacheProperties.class)
public class CaffeineCacheConfig {

    public static final String USER = "userCache";
    public static final String GOODS = "goodsCache";
    public static final String ORDER = "orderCache";
    public static final String DICT = "dictCache";

    /** 业务代码用注解直接引用的四个空间，缺一个就会在运行期抛 NoSuchCacheException */
    private static final Set<String> REQUIRED = Set.of(USER, GOODS, ORDER, DICT);

    @Bean
    public CacheManager cacheManager(CaffeineCacheProperties properties) {
        if (properties.getConfigs().isEmpty()) {
            throw new IllegalStateException("未配置任何缓存，请检查 caffeine.cache.configs");
        }

        List<Cache> caches = new ArrayList<>();
        properties.getConfigs().forEach((name, spec) -> caches.add(buildCache(name, spec)));

        // 早失败：配置里漏掉一个，启动时就说清楚缺哪个，
        // 而不是等第一次走到 @Cacheable 才抛 NoSuchCacheException
        List<String> missing = REQUIRED.stream()
                .filter(name -> !properties.getConfigs().containsKey(name))
                .sorted()
                .toList();
        if (!missing.isEmpty()) {
            throw new IllegalStateException("caffeine.cache.configs 缺少缓存空间：" + missing);
        }

        SimpleCacheManager manager = new SimpleCacheManager();
        manager.setCaches(caches);
        return manager;
    }

    private CaffeineCache buildCache(String name, CaffeineCacheProperties.CacheSpec spec) {
        Caffeine<Object, Object> builder = Caffeine.newBuilder().maximumSize(spec.getMaximumSize());

        if (spec.getExpireAfterWrite() != null) {
            builder.expireAfterWrite(spec.getExpireAfterWrite());
        }
        if (spec.getExpireAfterAccess() != null) {
            builder.expireAfterAccess(spec.getExpireAfterAccess());
        }
        if (spec.isRecordStats()) {
            builder.recordStats();
        }

        // 只记 key 和原因，不打 value：value 的 toString 可能很大，INFO 级别会把日志打爆
        builder.removalListener((key, value, cause) ->
                log.debug("缓存移除 name={} key={} cause={}", name, key, cause));

        log.info("初始化缓存 name={} maximumSize={} expireAfterWrite={} expireAfterAccess={}",
                name, spec.getMaximumSize(), spec.getExpireAfterWrite(), spec.getExpireAfterAccess());
        return new CaffeineCache(name, builder.build(), false);
    }
}