package org.asura.caffeine.config;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 每个缓存空间独立策略。
 *
 * <p>时间用 {@link Duration}，Boot 直接支持 {@code 1m} / {@code 60s} / {@code 24h} 这种写法，
 * 不用自己写字符串解析器，也不会因为单位不一致算错过期时间。
 *
 * <p>这里不再标 {@code @Component}：配置类一律由 {@link CaffeineCacheConfig} 上的
 * {@code @EnableConfigurationProperties} 显式引入。用 {@code @Component} + 组件扫描的写法看着省事，
 * 但它把"这个类是不是 bean"藏进了包扫描路径里，换个启动类或加了扫描限制就悄悄失效。
 */
@Getter
@Setter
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