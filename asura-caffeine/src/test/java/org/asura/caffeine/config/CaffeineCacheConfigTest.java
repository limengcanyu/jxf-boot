package org.asura.caffeine.config;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import com.github.benmanes.caffeine.cache.stats.CacheStats;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.cache.support.SimpleCacheManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 缓存按配置逐个构建：名字对得上、统计生效、未配置的名字返回 null、缺必需空间时启动失败。
 */
class CaffeineCacheConfigTest {

    @Test
    @DisplayName("按 configs 构建缓存，读写与统计都可用")
    void buildsConfiguredCaches() {
        Map<String, CaffeineCacheProperties.CacheSpec> specs = fullConfigs();
        CacheManager manager = buildManager(specs);

        assertThat(manager.getCacheNames())
                .containsExactlyInAnyOrderElementsOf(specs.keySet());

        CaffeineCache cache = (CaffeineCache) manager.getCache(CaffeineCacheConfig.USER);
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

    @Test
    @DisplayName("少配一个必需空间时启动失败，并点名缺哪个")
    void failsWhenRequiredCacheMissing() {
        Map<String, CaffeineCacheProperties.CacheSpec> specs = fullConfigs();
        specs.remove(CaffeineCacheConfig.DICT);

        assertThatThrownBy(() -> new CaffeineCacheConfig().cacheManager(propertiesOf(specs)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(CaffeineCacheConfig.DICT)
                // 缺的只有一个，另外三个不该被点出来
                .hasMessageNotContaining(CaffeineCacheConfig.USER);
    }

    @Test
    @DisplayName("关闭 recordStats 后统计全为 0，说明这个开关真的影响底层 cache")
    void recordStatsOffMeansNoStats() {
        Map<String, CaffeineCacheProperties.CacheSpec> specs = fullConfigs();
        specs.get(CaffeineCacheConfig.USER).setRecordStats(false);
        CacheManager manager = buildManager(specs);

        CaffeineCache cache = (CaffeineCache) manager.getCache(CaffeineCacheConfig.USER);
        cache.put("u1", "张三");
        cache.get("u1");

        assertThat(cache.getNativeCache().stats().hitCount()).isZero();
        assertThat(cache.getNativeCache().stats().requestCount()).isZero();
    }

    @Test
    @DisplayName("expireAfterWrite / expireAfterAccess 落到各自的策略上，容量按 maximumSize")
    void policiesReachNativeCache() {
        Map<String, CaffeineCacheProperties.CacheSpec> specs = fullConfigs();
        specs.put(CaffeineCacheConfig.USER, spec(5000, Duration.ofMinutes(1)));

        CaffeineCacheProperties.CacheSpec accessOnly = new CaffeineCacheProperties.CacheSpec();
        accessOnly.setMaximumSize(2000);
        accessOnly.setExpireAfterAccess(Duration.ofHours(24));
        specs.put(CaffeineCacheConfig.DICT, accessOnly);

        CacheManager manager = buildManager(specs);
        var userPolicy = ((CaffeineCache) manager.getCache(CaffeineCacheConfig.USER)).getNativeCache().policy();
        var dictPolicy = ((CaffeineCache) manager.getCache(CaffeineCacheConfig.DICT)).getNativeCache().policy();

        assertThat(userPolicy.expireAfterWrite()).as("写后过期要真的挂上").isPresent();
        assertThat(userPolicy.expireAfterAccess()).as("没配访问后过期就不该有").isEmpty();
        assertThat(userPolicy.eviction()).isPresent();
        assertThat(userPolicy.eviction().orElseThrow().getMaximum()).isEqualTo(5000);

        assertThat(dictPolicy.expireAfterAccess()).as("访问后过期要真的挂上").isPresent();
        assertThat(dictPolicy.expireAfterWrite()).as("两个 if 不能写反：只配 access 时 write 必须为空").isEmpty();
        assertThat(dictPolicy.eviction().orElseThrow().getMaximum()).isEqualTo(2000);
    }

    private CacheManager buildManager(Map<String, CaffeineCacheProperties.CacheSpec> specs) {
        SimpleCacheManager manager = (SimpleCacheManager) new CaffeineCacheConfig()
                .cacheManager(propertiesOf(specs));
        manager.afterPropertiesSet();
        return manager;
    }

    private CaffeineCacheProperties propertiesOf(Map<String, CaffeineCacheProperties.CacheSpec> specs) {
        CaffeineCacheProperties properties = new CaffeineCacheProperties();
        properties.setConfigs(new LinkedHashMap<>(specs));
        return properties;
    }

    /** 四个业务空间全给上，各用例只改自己关心的那一项 */
    private Map<String, CaffeineCacheProperties.CacheSpec> fullConfigs() {
        Map<String, CaffeineCacheProperties.CacheSpec> specs = new LinkedHashMap<>();
        specs.put(CaffeineCacheConfig.USER, spec(100, Duration.ofMinutes(1)));
        specs.put(CaffeineCacheConfig.GOODS, spec(100, Duration.ofMinutes(10)));
        specs.put(CaffeineCacheConfig.ORDER, spec(100, Duration.ofMinutes(2)));
        specs.put(CaffeineCacheConfig.DICT, spec(100, Duration.ofHours(1)));
        return specs;
    }

    private CaffeineCacheProperties.CacheSpec spec(long maximumSize, Duration expireAfterWrite) {
        CaffeineCacheProperties.CacheSpec spec = new CaffeineCacheProperties.CacheSpec();
        spec.setMaximumSize(maximumSize);
        spec.setExpireAfterWrite(expireAfterWrite);
        return spec;
    }
}