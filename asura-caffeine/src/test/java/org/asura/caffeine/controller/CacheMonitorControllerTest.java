package org.asura.caffeine.controller;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import org.asura.caffeine.config.CaffeineCacheConfig;
import org.asura.caffeine.config.CaffeineCacheProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.cache.CacheManager;
import org.springframework.cache.support.SimpleCacheManager;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 监控输出的口径。
 *
 * <p>这里不用 Spring 上下文：要断言的正是"一个刚建好、一次请求都没有的缓存"长什么样。
 * 走 {@code @SpringBootTest} 的话，上下文被别的测试类复用，缓存里早就有数据，
 * "零请求"这个前提永远构造不出来。
 */
class CacheMonitorControllerTest {

    private CacheMonitorController controller;
    private CacheManager cacheManager;

    @BeforeEach
    void setUp() {
        cacheManager = buildManager();
        controller = new CacheMonitorController(cacheManager);
    }

    @Test
    @DisplayName("零请求时命中率是 0，不是 100")
    void zeroRequestsReportsZeroHitRate() {
        Map<String, Object> stats = controller.stats();
        @SuppressWarnings("unchecked")
        Map<String, Object> userCache = (Map<String, Object>) stats.get(CaffeineCacheConfig.USER);

        // CacheStats.hitRate() 在 requestCount == 0 时返回 1.0，直接乘 100 就是 100%。
        // 这个数字比不显示更危险：刚启动、什么都没查过的缓存,界面显示"完美命中"。
        assertThat(userCache.get("requestCount")).isEqualTo(0L);
        assertThat(userCache.get("hitRate")).isEqualTo(0.0);
    }

    @Test
    @DisplayName("一问一中也只有 50%，统计是按真实请求算的")
    void hitRateReflectsRealRequests() {
        var cache = cacheManager.getCache(CaffeineCacheConfig.USER);
        cache.get("missing");          // miss
        cache.put("u1", "张三");
        cache.get("u1");               // hit

        @SuppressWarnings("unchecked")
        Map<String, Object> userCache = (Map<String, Object>) controller.stats().get(CaffeineCacheConfig.USER);

        assertThat(userCache.get("requestCount")).isEqualTo(2L);
        assertThat(userCache.get("hitCount")).isEqualTo(1L);
        assertThat(userCache.get("missCount")).isEqualTo(1L);
        assertThat(userCache.get("hitRate")).isEqualTo(50.0);
        assertThat(userCache.get("estimatedSize")).isEqualTo(1L);
    }

    @Test
    @DisplayName("四个缓存空间都在输出里，不会漏掉没访问过的")
    void allCachesAreListed() {
        assertThat(controller.stats()).containsOnlyKeys(
                CaffeineCacheConfig.USER,
                CaffeineCacheConfig.GOODS,
                CaffeineCacheConfig.ORDER,
                CaffeineCacheConfig.DICT);
    }

    @Test
    @DisplayName("缓存空间不是 CaffeineCache 时跳过，不抛 ClassCastException")
    void skipsNonCaffeineCache() {
        // 运维可能手工往 CacheManager 里注册了别的实现（比如 ConcurrentMapCache），
        // 监控是只读视图，碰到不认识的实现只能跳过，不能让整个 /caches 变成 500
        SimpleCacheManager mixed = new SimpleCacheManager();
        org.springframework.cache.concurrent.ConcurrentMapCache foreign =
                new org.springframework.cache.concurrent.ConcurrentMapCache("legacyCache");
        mixed.setCaches(java.util.List.of(foreign));
        mixed.afterPropertiesSet();

        Map<String, Object> stats = new CacheMonitorController(mixed).stats();

        assertThat(stats).doesNotContainKey("legacyCache").isEmpty();
    }

    private CacheManager buildManager() {
        Map<String, CaffeineCacheProperties.CacheSpec> specs = new LinkedHashMap<>();
        for (String name : new String[]{CaffeineCacheConfig.USER, CaffeineCacheConfig.GOODS,
                CaffeineCacheConfig.ORDER, CaffeineCacheConfig.DICT}) {
            CaffeineCacheProperties.CacheSpec spec = new CaffeineCacheProperties.CacheSpec();
            spec.setMaximumSize(100);
            spec.setExpireAfterWrite(Duration.ofMinutes(1));
            spec.setRecordStats(true);
            specs.put(name, spec);
        }
        CaffeineCacheProperties properties = new CaffeineCacheProperties();
        properties.setConfigs(specs);
        SimpleCacheManager manager = (SimpleCacheManager) new CaffeineCacheConfig().cacheManager(properties);
        manager.afterPropertiesSet();
        return manager;
    }
}