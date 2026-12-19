package org.asura.redis.service;

import org.asura.redis.config.AsuraRedisProperties;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * 缓存失效广播：本地 {@code @CacheEvict} 只清当前实例，其它实例的本地缓存
 * （Caffeine / 二级缓存）仍会读到旧值，需要发布一条消息让所有实例一起失效。
 *
 * <p>消息格式 {@code cacheName|key}，用简单分隔符即可；结构复杂时改成 JSON。</p>
 */
@Service
public class CacheInvalidationPublisher {

    public static final String SEPARATOR = "|";

    private final StringRedisTemplate stringRedisTemplate;
    private final AsuraRedisProperties properties;

    public CacheInvalidationPublisher(StringRedisTemplate stringRedisTemplate, AsuraRedisProperties properties) {
        this.stringRedisTemplate = stringRedisTemplate;
        this.properties = properties;
    }

    public void publish(String cacheName, String key) {
        if (cacheName == null || cacheName.contains(SEPARATOR) || key == null || key.contains(SEPARATOR)) {
            throw new IllegalArgumentException("cacheName / key 不能为空且不能包含 '" + SEPARATOR + "'");
        }
        stringRedisTemplate.convertAndSend(properties.getInvalidationChannel(), cacheName + SEPARATOR + key);
    }
}