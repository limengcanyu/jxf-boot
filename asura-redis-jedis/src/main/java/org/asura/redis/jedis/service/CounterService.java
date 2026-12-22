package org.asura.redis.jedis.service;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;

/**
 * 计数与限流。
 *
 * <p>两段逻辑都用 Lua 脚本实现，而不是 Java 里先 {@code INCR} 再 {@code EXPIRE}：
 * 两条命令之间一旦断开或抛异常，key 会永久留在 Redis 里没有过期时间，
 * 计数器的窗口就再也复位不了。Lua 在 Redis 里是单线程原子执行的，没有这个缝隙。
 *
 * <p>也正因为是原子脚本，{@code RedisScript} 对象被定义成静态常量复用，
 * 不用每次调用重新解析脚本文本。
 */
@Service
public class CounterService {

    /** key 统一前缀，方便在 redis-cli 里按 pattern 清理。 */
    public static final String KEY_PREFIX = "asura:counter:";

    /**
     * 自增并在首次写入时设置过期时间。
     *
     * <p>KEYS[1]=计数 key，ARGV[1]=过期秒数。
     */
    private static final RedisScript<Long> INCREMENT_WITH_TTL = new DefaultRedisScript<>("""
            local current = redis.call('INCR', KEYS[1])
            if current == 1 then
                redis.call('EXPIRE', KEYS[1], ARGV[1])
            end
            return current
            """, Long.class);

    /**
     * 固定窗口限流：窗口内第 N 次请求返回 1，超出返回 0。
     *
     * <p>KEYS[1]=计数 key，ARGV[1]=上限，ARGV[2]=窗口秒数。
     */
    private static final RedisScript<Long> FIXED_WINDOW_LIMIT = new DefaultRedisScript<>("""
            local current = redis.call('INCR', KEYS[1])
            if current == 1 then
                redis.call('EXPIRE', KEYS[1], ARGV[2])
            end
            if current > tonumber(ARGV[1]) then
                return 0
            end
            return 1
            """, Long.class);

    private final StringRedisTemplate stringRedisTemplate;

    public CounterService(StringRedisTemplate stringRedisTemplate) {
        this.stringRedisTemplate = stringRedisTemplate;
    }

    /**
     * 自增一次。
     *
     * @param name 计数器名，会拼上 {@link #KEY_PREFIX}
     * @param ttl  过期时间，从第一次自增开始算
     * @return 自增后的值，从 1 开始
     */
    public long increment(String name, Duration ttl) {
        requireTtl(ttl);
        Long current = stringRedisTemplate.execute(INCREMENT_WITH_TTL, List.of(key(name)),
                String.valueOf(ttl.toSeconds()));
        return current == null ? 0L : current;
    }

    /**
     * 固定窗口限流判断。
     *
     * @param name   被限流的对象名（如接口名 + 用户 id）
     * @param limit  窗口内允许的次数
     * @param window 窗口长度
     * @return {@code true} 表示放行
     */
    public boolean tryAcquire(String name, int limit, Duration window) {
        requireLimit(limit);
        requireTtl(window);
        Long allowed = stringRedisTemplate.execute(FIXED_WINDOW_LIMIT, List.of(key("limit:" + name)),
                String.valueOf(limit), String.valueOf(window.toSeconds()));
        return allowed != null && allowed == 1L;
    }

    /**
     * Redis 能接受的最大过期秒数。
     *
     * <p>Redis 在 {@code EXPIRE} 里把秒换算成毫秒再判上限，超过 {@code Long.MAX_VALUE / 1000}
     * 直接回 {@code ERR invalid expire time}，在调用方看来是一个 500"服务故障"。
     */
    private static final long MAX_TTL_SECONDS = Long.MAX_VALUE / 1000;

    /**
     * 校验过期时间。
     *
     * <p>{@code EXPIRE key 0} 与 {@code EXPIRE key -5} 都不是错误：Redis 把它们解释成"立即过期"，
     * 于是 {@code INCR} 刚写进去的 key 当场被删掉。接口回 200、{@code value=1}、{@code ttlSeconds=0}，
     * 但下一次调用又从 1 开始——计数器彻底失效，而客户端看不出任何异样。
     */
    private static void requireTtl(Duration ttl) {
        if (ttl == null) {
            throw new IllegalArgumentException("ttl 不能为 null：没有过期时间的计数器会永久驻留 Redis");
        }
        if (ttl.isZero() || ttl.isNegative()) {
            throw new IllegalArgumentException("ttl 必须是正数，收到 " + ttl.toSeconds()
                    + "：EXPIRE 传 0 或负数会让 Redis 立刻删掉 key，计数永远从 1 开始");
        }
        if (ttl.toSeconds() > MAX_TTL_SECONDS) {
            throw new IllegalArgumentException("ttl 太大，收到 " + ttl.toSeconds() + " 秒，Redis 上限 "
                    + MAX_TTL_SECONDS + " 秒");
        }
    }

    /**
     * 校验窗口内允许次数。
     *
     * <p>0 与负数在 Lua 里表现为"窗口内第 1 次就超限"：接口恒回 429，看起来像限流生效，
     * 实际是这个 name 被永久封死。要停用一个接口应该是配置层面的事，不该由调用方用 0 表达。
     */
    private static void requireLimit(int limit) {
        if (limit < 1) {
            throw new IllegalArgumentException("limit 必须是正整数，收到 " + limit + "：0 或负数会让该 name 恒被拒绝");
        }
    }

    /** 读取当前计数，key 不存在返回 0。 */
    public long current(String name) {
        String value = stringRedisTemplate.opsForValue().get(key(name));
        return value == null ? 0L : Long.parseLong(value);
    }

    /** 剩余存活时间，key 不存在返回 {@link Duration#ZERO}。 */
    public Duration ttl(String name) {
        Long seconds = stringRedisTemplate.getExpire(key(name));
        return seconds == null || seconds < 0 ? Duration.ZERO : Duration.ofSeconds(seconds);
    }

    /** 清掉一个计数器。 */
    public void reset(String name) {
        stringRedisTemplate.delete(key(name));
    }

    static String key(String name) {
        return KEY_PREFIX + name;
    }
}
