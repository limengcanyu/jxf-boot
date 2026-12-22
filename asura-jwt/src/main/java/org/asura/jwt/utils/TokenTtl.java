package org.asura.jwt.utils;

import java.time.Duration;

/**
 * 令牌有效期的统一校验。
 *
 * <p>为什么要有下限：{@code now.plus(ttl)} 对 {@code ttl <= 0} 会给出一个"已经过去"的 {@code exp}，
 * 签发本身不报错、令牌落库也不报错，只是之后每一次解析都抛 {@link io.jsonwebtoken.ExpiredJwtException}。
 * 传 0 表示"即签即过期"，传负数表示"签的时候就过期了"——这两种都不是有效配置，而是把
 * 毫秒当秒、把秒当分这类单位写错的典型症状（例如想写 15 分钟却写成 {@code Duration.ofMillis(15)}）。
 * 与其签出一个当场作废的令牌，不如在签发入口就拒绝。
 *
 * <p>{@code null} 是<b>明确选择</b>的"永不过期"，必须由调用方显式传，不放行这个方法之外的任何值。
 */
final class TokenTtl {

    /** 有效期下限。 */
    static final Duration MIN = Duration.ofSeconds(1);

    private TokenTtl() {
    }

    static Duration requireValid(Duration ttl) {
        if (ttl != null && ttl.compareTo(MIN) < 0) {
            throw new IllegalArgumentException(
                    "令牌有效期必须至少 " + MIN.toMillis() + "ms，否则签出来就是一张过期令牌：" + ttl
                            + "（不带单位的数值容易把秒当毫秒；永不过期请显式传 null）");
        }
        return ttl;
    }
}