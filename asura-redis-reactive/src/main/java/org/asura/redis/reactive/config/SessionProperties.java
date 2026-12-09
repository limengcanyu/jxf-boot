package org.asura.redis.reactive.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 业务侧的 Redis 配置。连接参数仍交给 {@code spring.data.redis.*}，这里只管"业务必须自己决定"的项。
 *
 * @param keyPrefix    key 前缀，多应用共用一个 db 时靠它隔离
 * @param sessionTtl   会话过期时间
 * @param rankingSize  排行榜保留的条目数
 */
@ConfigurationProperties("asura.redis-reactive")
public record SessionProperties(
        @DefaultValue("asura") String keyPrefix,
        @DefaultValue("30m") Duration sessionTtl,
        @DefaultValue("100") int rankingSize) {

    public SessionProperties {
        if (keyPrefix == null || keyPrefix.isBlank()) {
            throw new IllegalArgumentException("asura.redis-reactive.key-prefix 不能为空");
        }
        if (sessionTtl == null || sessionTtl.isNegative() || sessionTtl.isZero()) {
            throw new IllegalArgumentException("asura.redis-reactive.session-ttl 必须为正数");
        }
        if (rankingSize <= 0) {
            throw new IllegalArgumentException("asura.redis-reactive.ranking-size 必须为正数，实际 " + rankingSize);
        }
    }

    /** 去掉首尾冒号，避免拼出 {@code asura::session:1} 这种 key。 */
    public String normalizedPrefix() {
        String prefix = keyPrefix.trim();
        while (prefix.startsWith(":")) {
            prefix = prefix.substring(1);
        }
        while (prefix.endsWith(":")) {
            prefix = prefix.substring(0, prefix.length() - 1);
        }
        if (prefix.isBlank()) {
            throw new IllegalArgumentException("asura.redis-reactive.key-prefix 规范化后为空");
        }
        return prefix;
    }
}
