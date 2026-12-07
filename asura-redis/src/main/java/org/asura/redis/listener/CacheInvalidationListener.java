package org.asura.redis.listener;

import org.asura.redis.service.CacheInvalidationPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * 接收缓存失效广播并清理本实例缓存。
 *
 * <p>监听器里不要做重活：Pub/Sub 是"至多一次"投递，Redis 重启或客户端断线会丢消息，
 * 所以失效消息只作为补充手段，TTL 才是兜底。</p>
 */
@Component
public class CacheInvalidationListener implements MessageListener {

    private static final Logger log = LoggerFactory.getLogger(CacheInvalidationListener.class);

    private final CacheManager cacheManager;

    public CacheInvalidationListener(CacheManager cacheManager) {
        this.cacheManager = cacheManager;
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        String body = new String(message.getBody(), StandardCharsets.UTF_8);
        int idx = body.indexOf(CacheInvalidationPublisher.SEPARATOR);
        if (idx <= 0 || idx == body.length() - 1) {
            log.warn("忽略格式错误的失效消息: {}", body);
            return;
        }
        String cacheName = body.substring(0, idx);
        String key = body.substring(idx + 1);
        Cache cache = cacheManager.getCache(cacheName);
        if (cache == null) {
            log.warn("缓存不存在，忽略失效消息 cache={}", cacheName);
            return;
        }
        cache.evict(key);
        log.debug("已按广播失效缓存 cache={} key={}", cacheName, key);
    }
}