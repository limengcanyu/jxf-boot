package org.asura.redis.domain;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * 缓存示例用的订单。用 record 表达不可变值对象，JSON 序列化不需要 getter 样板代码。
 */
public record Order(String id, String userId, BigDecimal amount, String status, Instant createdAt) {
}