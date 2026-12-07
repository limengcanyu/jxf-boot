package org.asura.caffeine.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 每个缓存空间独立策略。
 *
 * 时间用 Duration，Boot 直接支持 1m / 60s / 24h 这种写法，
 * 不用自己写字符串解析器，也不会因为单位不一致算错过期时间。
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "caffeine.cache")
public class CaffeineCacheProperties {

    private Map<String, CacheSpec> configs = new LinkedHashMap<>();

    @Getter
    @Setter
    public static class CacheSpec {
        private long maximumSize = 10_000;
        private Duration expireAfterWrite;
        private Duration expireAfterAccess;
        private boolean recordStats = true;
    }
}
