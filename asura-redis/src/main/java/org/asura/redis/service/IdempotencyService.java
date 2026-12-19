package org.asura.redis.service;

import org.asura.redis.RedisKeys;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Optional;

/**
 * 幂等控制：靠 Redis {@code SET key value NX PX ttl} 抢占"处理中"标记，
 * 多实例部署时天然互斥。
 *
 * <p>典型用法（下单、支付回调）：</p>
 * <pre>
 * if (!idempotencyService.tryBegin(key, ttl)) {
 *     return idempotencyService.completedResult(key).orElse("处理中，请稍后");
 * }
 * try {
 *     String result = doBusiness();
 *     idempotencyService.markDone(key, result, doneTtl);
 *     return result;
 * } catch (RuntimeException e) {
 *     idempotencyService.release(key);   // 失败要放行，否则重试永远进不来
 *     throw e;
 * }
 * </pre>
 */
@Service
public class IdempotencyService {

    private static final String PROCESSING = "PROCESSING";
    private static final String DONE_PREFIX = "DONE|";

    private final StringRedisTemplate stringRedisTemplate;
    private final RedisKeys keys;

    public IdempotencyService(StringRedisTemplate stringRedisTemplate, RedisKeys keys) {
        this.stringRedisTemplate = stringRedisTemplate;
        this.keys = keys;
    }

    public boolean tryBegin(String businessKey, Duration ttl) {
        return Boolean.TRUE.equals(stringRedisTemplate.opsForValue()
                .setIfAbsent(keys.idempotency(businessKey), PROCESSING, requirePositive(ttl)));
    }

    public void markDone(String businessKey, String payload, Duration ttl) {
        stringRedisTemplate.opsForValue()
                .set(keys.idempotency(businessKey), DONE_PREFIX + (payload == null ? "" : payload),
                        requirePositive(ttl));
    }

    /**
     * TTL 必须大于 0。
     *
     * <p>0 或负数会在 Redis 侧变成 {@code SET ... PX 0}，直接报 "invalid expire time"——
     * 错误信息不指向调用方传的 Duration，排查时得一路追到这里。占位没有过期时间也不行：
     * 进程崩溃后半截请求会永久卡在 PROCESSING，重试永远进不来。</p>
     */
    private static Duration requirePositive(Duration ttl) {
        if (ttl == null || ttl.toMillis() <= 0) {
            throw new IllegalArgumentException("幂等 TTL 必须是大于 0 的时长（至少 1 毫秒），当前 " + ttl);
        }
        return ttl;
    }

    /** 已完成时返回上次的业务结果，处理中返回空。 */
    public Optional<String> completedResult(String businessKey) {
        String value = stringRedisTemplate.opsForValue().get(keys.idempotency(businessKey));
        if (value == null || !value.startsWith(DONE_PREFIX)) {
            return Optional.empty();
        }
        return Optional.of(value.substring(DONE_PREFIX.length()));
    }

    public boolean isProcessing(String businessKey) {
        return PROCESSING.equals(stringRedisTemplate.opsForValue().get(keys.idempotency(businessKey)));
    }

    /** 业务失败时释放占位，允许调用方重试。 */
    public void release(String businessKey) {
        stringRedisTemplate.delete(keys.idempotency(businessKey));
    }
}