package org.asura.redis.jedis.dto;

/**
 * 缓存写入请求体。
 *
 * @param value      要缓存的值
 * @param ttlSeconds 过期秒数
 */
public record CacheEntry(String value, int ttlSeconds) {
}
