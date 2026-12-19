package org.asura.redis.service;

/**
 * 限流结果。{@code retryAfterMillis} 可直接写进 HTTP 的 {@code Retry-After} 头。
 */
public record RateLimitResult(String key, boolean allowed, long current, long limit,
                             long remaining, long retryAfterMillis) {
}