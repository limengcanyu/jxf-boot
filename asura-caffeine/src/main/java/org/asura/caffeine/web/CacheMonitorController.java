package org.asura.caffeine.web;

import com.github.benmanes.caffeine.cache.stats.CacheStats;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 缓存监控。命中率是最关键的指标，跌到 90% 以下通常说明 key 设计或过期时间有问题。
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
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("hitRate", Math.round(stats.hitRate() * 10_000) / 100.0);
            item.put("requestCount", stats.requestCount());
            item.put("hitCount", stats.hitCount());
            item.put("missCount", stats.missCount());
            item.put("evictionCount", stats.evictionCount());
            item.put("estimatedSize", caffeineCache.getNativeCache().estimatedSize());
            result.put(name, item);
        }
        return result;
    }
}
