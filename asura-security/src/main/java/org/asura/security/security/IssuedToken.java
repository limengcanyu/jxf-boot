package org.asura.security.security;

import java.time.Instant;

/**
 * 刚签发出去的令牌。
 *
 * @param value     紧凑格式的 JWT 字符串
 * @param expiresAt 过期时间，一并返回给客户端，前端据此安排刷新时机
 */
public record IssuedToken(String value, Instant expiresAt) {
}