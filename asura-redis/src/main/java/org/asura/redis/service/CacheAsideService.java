package org.asura.redis.service;

import org.asura.redis.config.AsuraRedisProperties;
import org.asura.redis.support.RedisKeys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * 手写 cache-aside：解决注解缓存解决不了的两个问题。
 *
 * <ul>
 *   <li><b>穿透</b>：查不到的数据缓存一个"空值标记"（短 TTL），拦住后续请求打库；</li>
 *   <li><b>击穿</b>：热点 key 过期瞬间，只放一个线程去重建（Redis SETNX 互斥），
 *       其它线程短暂等待并复用结果。</li>
 * </ul>
 *
 * <p>这个类刻意只用 String 命令 + JSON 模板，不依赖 Spring Cache 抽象，便于在任意 service 里复用。</p>
 */
@Service
public class CacheAsideService {

    private static final Logger log = LoggerFactory.getLogger(CacheAsideService.class);
    private static final Duration POLL_INTERVAL = Duration.ofMillis(20);

    private final StringRedisTemplate stringRedisTemplate;
    private final RedisTemplate<String, Object> redisTemplate;
    private final RedisKeys keys;
    private final AsuraRedisProperties properties;

    public CacheAsideService(StringRedisTemplate stringRedisTemplate,
                             RedisTemplate<String, Object> redisTemplate,
                             RedisKeys keys,
                             AsuraRedisProperties properties) {
        this.stringRedisTemplate = stringRedisTemplate;
        this.redisTemplate = redisTemplate;
        this.keys = keys;
        this.properties = properties;
    }

    /**
     * 读缓存，未命中则回源并写缓存。
     *
     * @param loader 回源逻辑，返回 {@link Optional#empty()} 表示数据不存在（会写空值标记）
     */
    @SuppressWarnings("unchecked")
    public <T> Optional<T> getOrLoad(String namespace, String id, Supplier<Optional<T>> loader) {
        String valueKey = keys.value(namespace, id);
        String nullKey = keys.nullMarker(namespace, id);

        if (isNullMarked(nullKey)) {
            return Optional.empty();
        }
        Optional<T> cached = read(valueKey);
        if (cached.isPresent()) {
            return cached;
        }

        String lockKey = keys.rebuildLock(namespace, id);
        boolean locked = Boolean.TRUE.equals(
                stringRedisTemplate.opsForValue().setIfAbsent(lockKey, "1", properties.getRebuildLockTtl()));
        if (!locked) {
            Optional<T> awaited = awaitRebuild(valueKey, nullKey);
            if (awaited != null) {
                return awaited;
            }
            log.warn("等待缓存重建超时，降级为直接回源 namespace={} id={}", namespace, id);
            return loader.get();
        }

        try {
            // 双检：拿到锁的这段时间里，别人可能已经重建完成
            if (isNullMarked(nullKey)) {
                return Optional.empty();
            }
            Optional<T> recheck = read(valueKey);
            if (recheck.isPresent()) {
                return recheck;
            }
            Optional<T> loaded = loader.get();
            if (loaded.isPresent()) {
                redisTemplate.opsForValue().set(valueKey, loaded.get(), properties.getDefaultTtl());
            } else {
                stringRedisTemplate.opsForValue().set(nullKey, "1", properties.getNullMarkerTtl());
            }
            return loaded;
        } finally {
            stringRedisTemplate.delete(lockKey);
        }
    }

    /** 数据变更后显式失效（正常应与 DB 更新放在同一事务提交之后）。 */
    public void evict(String namespace, String id) {
        stringRedisTemplate.delete(keys.value(namespace, id));
        stringRedisTemplate.delete(keys.nullMarker(namespace, id));
    }

    private boolean isNullMarked(String nullKey) {
        return Boolean.TRUE.equals(stringRedisTemplate.hasKey(nullKey));
    }

    @SuppressWarnings("unchecked")
    private <T> Optional<T> read(String valueKey) {
        Object value = redisTemplate.opsForValue().get(valueKey);
        return value == null ? Optional.empty() : Optional.of((T) value);
    }

    /**
     * 等待其它线程重建完成。
     *
     * @return 重建结果；返回 {@code null} 表示等待超时，调用方应自行回源
     */
    private <T> Optional<T> awaitRebuild(String valueKey, String nullKey) {
        long deadline = System.nanoTime() + properties.getRebuildWaitTimeout().toNanos();
        while (System.nanoTime() < deadline) {
            if (isNullMarked(nullKey)) {
                return Optional.empty();
            }
            Optional<T> cached = read(valueKey);
            if (cached.isPresent()) {
                return cached;
            }
            try {
                Thread.sleep(POLL_INTERVAL.toMillis());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
        return null;
    }
}