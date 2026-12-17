package org.asura.redis.service;

import org.asura.redis.RedisKeys;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;

/**
 * 基于 Redis + Lua 的固定窗口限流，多实例共享同一个计数。
 *
 * <p>固定窗口的已知缺陷是"窗口边界双倍流量"（上一秒末尾和下一秒开头各打满一次）。
 * 需要更平滑时换成滑动窗口（ZSET 存时间戳）或令牌桶脚本，对外方法签名不变。</p>
 */
@Service
public class RateLimiterService {

    private final StringRedisTemplate stringRedisTemplate;
    private final RedisKeys keys;
    private final DefaultRedisScript<List> fixedWindowScript;

    public RateLimiterService(StringRedisTemplate stringRedisTemplate, RedisKeys keys) {
        this.stringRedisTemplate = stringRedisTemplate;
        this.keys = keys;
        this.fixedWindowScript = new DefaultRedisScript<>();
        this.fixedWindowScript.setLocation(new ClassPathResource("lua/fixed_window.lua"));
        this.fixedWindowScript.setResultType(List.class);
    }

    /**
     * 尝试获取一个配额。
     *
     * @param name   限流维度，例如 {@code user:U-1}、{@code api:/orders}
     * @param limit  窗口内允许的次数
     * @param window 窗口长度
     */
    public RateLimitResult tryAcquire(String name, int limit, Duration window) {
        if (limit <= 0) {
            throw new IllegalArgumentException("limit 必须大于 0");
        }
        if (window == null || window.isNegative() || window.isZero()) {
            throw new IllegalArgumentException("window 必须大于 0");
        }
        long windowMillis = window.toMillis();
        if (windowMillis <= 0) {
            // 亚毫秒窗口 toMillis() 会截断成 0，脚本里的 PEXPIRE key 0 直接把计数器删掉：
            // 每次请求都从 1 开始，限流看起来在跑、其实一次都没拦住
            throw new IllegalArgumentException("window 至少 1 毫秒，当前 " + window);
        }
        String key = keys.counter("rate", name, Long.toString(windowMillis));

        List<?> reply = stringRedisTemplate.execute(fixedWindowScript, List.of(key),
                Long.toString(windowMillis));
        if (reply == null || reply.size() < 2) {
            throw new IllegalStateException("限流脚本返回异常: " + reply);
        }
        long current = ((Number) reply.get(0)).longValue();
        long ttl = ((Number) reply.get(1)).longValue();
        boolean allowed = current <= limit;
        return new RateLimitResult(key, allowed, current, limit,
                Math.max(0, limit - current), Math.max(0, ttl));
    }
}