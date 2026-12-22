package org.asura.redis.jedis.service;

import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Optional;

/**
 * 对象缓存。
 *
 * <p>这里演示的是 {@link RedisTemplate} 存对象——value 由
 * {@link org.asura.redis.jedis.config.RedisConfig} 里的 JSON 序列化器处理，
 * 存进 Redis 的是一段可读的 JSON，不是 Java 序列化后的二进制。
 */
@Service
public class CacheService {

    /** key 统一前缀。 */
    public static final String KEY_PREFIX = "asura:cache:";

    private final RedisTemplate<String, Object> redisTemplate;

    public CacheService(RedisTemplate<String, Object> redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    /**
     * 写入并设置过期时间。
     *
     * @param key      业务键
     * @param value    任意可被 JSON 序列化的对象
     * @param ttl      过期时间
     */
    public void put(String key, Object value, Duration ttl) {
        // value=null 不会报错：写进去的是字面量 "null"，读回来 Jackson 反序列化成 null，
        // Optional.ofNullable 再判成未命中——写成功 200、读永远 404，调用方以为缓存住了
        if (value == null) {
            throw new IllegalArgumentException("缓存值不能为 null：写进去的 JSON 是 null，读回来一律当未命中");
        }
        redisTemplate.opsForValue().set(key(key), value, ttl);
    }

    /** 读取，未命中返回 {@link Optional#empty()}。 */
    public Optional<Object> get(String key) {
        return Optional.ofNullable(redisTemplate.opsForValue().get(key(key)));
    }

    /** 删除。 */
    public boolean evict(String key) {
        return Boolean.TRUE.equals(redisTemplate.delete(key(key)));
    }

    static String key(String key) {
        return KEY_PREFIX + key;
    }
}
