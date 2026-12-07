package org.asura.guava;

import com.google.common.util.concurrent.RateLimiter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * 令牌桶注册表：按业务 key 复用限流器。
 *
 * 用 computeIfAbsent 而不是 containsKey + put，避免并发首次请求建出两个桶，
 * 那样实际放行速率会翻倍。
 */
@Slf4j
@Component
public class GuavaRateLimiterRegistry {

    private final Map<String, RateLimiter> limiters = new ConcurrentHashMap<>();

    /**
     * @param key              业务唯一键，同一个键共用一个令牌桶
     * @param permitsPerSecond 每秒放行数，仅首次创建时生效
     * @param timeout          等待令牌的最长时间，0 表示不等待
     */
    public boolean tryAcquire(String key, double permitsPerSecond, long timeout, TimeUnit unit) {
        RateLimiter limiter = limiters.computeIfAbsent(key, k -> {
            log.info("创建令牌桶 key={} permitsPerSecond={}", k, permitsPerSecond);
            return RateLimiter.create(permitsPerSecond);
        });
        return limiter.tryAcquire(timeout, unit);
    }

    /** 当前已创建的桶数量，用于监控与测试 */
    public int size() {
        return limiters.size();
    }
}
