package org.asura.caffeine.controller;

import java.util.LinkedHashMap;
import java.util.Map;

import com.github.benmanes.caffeine.cache.stats.CacheStats;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 缓存监控。命中率是最关键的指标，跌到 90% 以下通常说明 key 设计或过期时间有问题。
 *
 * <p>注意 {@link CacheStats#hitRate()} 在 {@code requestCount == 0} 时返回的是 <b>1.0</b>，
 * 不是一个空值——直接拿它乘以 100，刚启动、一次请求都没有的缓存会显示"命中率 100%"。
 * 这个数字比不显示更糟：它让人以为缓存工作得很好。这里在零请求时显式返回 0。
 */
@RestController
@RequestMapping("/api/monitor")
public class CacheMonitorController {

    private final CacheManager cacheManager;

    public CacheMonitorController(CacheManager cacheManager) {
        this.cacheManager = cacheManager;
    }

    @GetMapping("/caches")
    public Map<String, Object> stats() {
        Map<String, Object> result = new LinkedHashMap<>();
        for (String name : cacheManager.getCacheNames()) {
            Cache cache = cacheManager.getCache(name);
            if (!(cache instanceof CaffeineCache caffeineCache)) {
                continue;
            }
            CacheStats stats = caffeineCache.getNativeCache().stats();
            long requestCount = stats.requestCount();

            Map<String, Object> item = new LinkedHashMap<>();
            // 零请求时 hitRate() 会返回 1.0，必须自己判空，否则监控显示 100%
            item.put("hitRate", requestCount == 0 ? 0.0 : percent(stats.hitRate()));
            item.put("requestCount", requestCount);
            item.put("hitCount", stats.hitCount());
            item.put("missCount", stats.missCount());
            item.put("evictionCount", stats.evictionCount());
            item.put("estimatedSize", caffeineCache.getNativeCache().estimatedSize());
            result.put(name, item);
        }
        return result;
    }

    /** 保留两位小数的百分比，避免 33.33333333333333 这种输出 */
    private double percent(double ratio) {
        return Math.round(ratio * 10_000) / 100.0;
    }
}