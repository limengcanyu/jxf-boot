package org.asura.redisson.rate;

import org.redisson.api.RRateLimiter;
import org.redisson.api.RateType;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;

import java.time.Duration;

/**
 * Redisson 令牌桶限流：{@code RRateLimiter} 在 Redis 里维护令牌桶状态，
 * 多实例共享，{@code tryAcquire(permits)} 原子地扣减令牌。
 *
 * <p>与手写 Lua 固定窗口相比：它是令牌桶（允许短时突发、按速率平滑补充），
 * 语义更接近"每秒 N 个"，且不用自己写脚本；代价是依赖 Redisson。</p>
 */
@Service
public class RedissonRateLimiterService {

    private static final String KEY_PREFIX = "asura:rate:";

    private final RedissonClient redissonClient;

    public RedissonRateLimiterService(RedissonClient redissonClient) {
        this.redissonClient = redissonClient;
    }

    /**
     * 按配置初始化（幂等）后尝试获取 1 个令牌。
     *
     * @param name   限流维度
     * @param permits 窗口内允许的令牌数
     * @param window  窗口长度
     */
    public RateLimitState tryAcquire(String name, long permits, Duration window) {
        if (permits <= 0) {
            throw new IllegalArgumentException("permits 必须大于 0");
        }
        if (window == null || window.isZero() || window.isNegative()) {
            throw new IllegalArgumentException("window 必须大于 0");
        }
        RRateLimiter limiter = redissonClient.getRateLimiter(KEY_PREFIX + name);
        // trySetRate 只在未初始化时生效，重复调用不会覆盖已有配置——集群里每个实例都调一次是安全的
        limiter.trySetRate(RateType.OVERALL, permits, window);
        boolean allowed = limiter.tryAcquire();
        return new RateLimitState(name, allowed, limiter.availablePermits(), permits, window.toMillis());
    }

    /** 重置某个维度的令牌桶（运维接口或测试用）。 */
    public boolean reset(String name) {
        return redissonClient.getRateLimiter(KEY_PREFIX + name).delete();
    }

    public record RateLimitState(String name, boolean allowed, long availablePermits,
                                 long permitsPerWindow, long windowMillis) {
    }
}