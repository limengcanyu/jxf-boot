package org.asura.redis.jedis.dto;

/**
 * 缓存写入请求体。
 *
 * <p>{@code ttlSeconds} 是原始 {@code int}，两个坑都在这一个字段上：
 * 一是 Jackson 默认 {@code ACCEPT_FLOAT_AS_INT=true}，{@code 1.9} 会被静默截成 1；
 * 二是它没有下界约束，0 会被当成"不过期"、负数要打到 Redis 才报错。
 * 前者由 {@code spring.jackson.deserialization.accept-float-as-int=false} 拦在反序列化阶段，
 * 后者由 {@code RedisController#put} 显式校验。
 *
 * @param value      要缓存的值
 * @param ttlSeconds 过期秒数，必须大于 0
 */
public record CacheEntry(String value, int ttlSeconds) {
}