package org.asura.caffeine.config;

import com.github.benmanes.caffeine.cache.stats.CacheStats;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.cache.support.SimpleCacheManager;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 缓存按配置逐个构建：名字对得上、统计生效、未配置的名字返回 null。
 */
class CaffeineCacheConfigTest {

    @Test
    @DisplayName("按 configs 构建缓存，读写与统计都可用")
    void buildsConfiguredCaches() {
        CacheManager manager = buildManager(Map.of("userCache", spec(100, Duration.ofMinutes(1))));

        assertThat(manager.getCacheNames()).containsExactly("userCache");

        CaffeineCache cache = (CaffeineCache) manager.getCache("userCache");
        assertThat(cache).isNotNull();
        cache.put("u1", "张三");
        assertThat(cache.get("u1", String.class)).isEqualTo("张三");

        CacheStats stats = cache.getNativeCache().stats();
        assertThat(stats.hitCount()).as("一次命中").isEqualTo(1);
        assertThat(stats.missCount()).isZero();

        assertThat(manager.getCache("notConfigured")).isNull();
    }

    @Test
    @DisplayName("没配置任何缓存时启动直接失败，而不是运行到一半 NPE")
    void failsWhenNoConfig() {
        CaffeineCacheProperties properties = new CaffeineCacheProperties();

        assertThatThrownBy(() -> new CaffeineCacheConfig().cacheManager(properties))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("caffeine.cache.configs");
    }

    private CacheManager buildManager(Map<String, CaffeineCacheProperties.CacheSpec> specs) {
        CaffeineCacheProperties properties = new CaffeineCacheProperties();
        properties.setConfigs(new LinkedHashMap<>(specs));
        SimpleCacheManager manager = (SimpleCacheManager) new CaffeineCacheConfig().cacheManager(properties);
        manager.afterPropertiesSet();
        return manager;
    }

    private CaffeineCacheProperties.CacheSpec spec(long maximumSize, Duration expireAfterWrite) {
        CaffeineCacheProperties.CacheSpec spec = new CaffeineCacheProperties.CacheSpec();
        spec.setMaximumSize(maximumSize);
        spec.setExpireAfterWrite(expireAfterWrite);
        return spec;
    }
}
