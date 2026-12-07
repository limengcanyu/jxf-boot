package org.asura.redis.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Redis 使用侧的配置。
 *
 * <p>只保留“业务必须显式决定”的项：key 前缀、默认 TTL、空值标记 TTL、缓存重建锁参数，
 * 以及按 cache 名覆盖 TTL 的映射表。连接参数仍交给 {@code spring.data.redis.*}。</p>
 */
@ConfigurationProperties(prefix = "asura.redis")
public class AsuraRedisProperties {

    /** key 前缀：多应用共用同一个 db 时靠它隔离，避免互相覆盖。 */
    private String keyPrefix = "asura";

    /** 默认缓存 TTL。 */
    private Duration defaultTtl = Duration.ofMinutes(30);

    /** 空值标记 TTL：防穿透用的短 TTL，远小于正常缓存。 */
    private Duration nullMarkerTtl = Duration.ofSeconds(60);

    /** 缓存重建互斥锁 TTL：必须大于重建耗时，避免锁早于重建释放。 */
    private Duration rebuildLockTtl = Duration.ofSeconds(5);

    /** 等待其它线程重建缓存的最长时间，超时后本线程直接回源，避免无限等待。 */
    private Duration rebuildWaitTimeout = Duration.ofMillis(500);

    /** 缓存失效广播频道。 */
    private String invalidationChannel = "asura:cache:invalidate";

    /** 按 cache 名覆盖 TTL，未配置的用 {@link #defaultTtl}。 */
    private Map<String, Duration> caches = new LinkedHashMap<>();

    /**
     * 规范化后的前缀：去空白、去首尾冒号。配置成空白直接失败，避免生成 "::order:1" 这种 key。
     */
    public String normalizedKeyPrefix() {
        String raw = keyPrefix == null ? "" : keyPrefix.trim();
        while (raw.startsWith(":")) {
            raw = raw.substring(1);
        }
        while (raw.endsWith(":")) {
            raw = raw.substring(0, raw.length() - 1);
        }
        if (raw.isBlank()) {
            throw new IllegalStateException("asura.redis.key-prefix 不能为空");
        }
        return raw;
    }

    public String getKeyPrefix() {
        return keyPrefix;
    }

    public void setKeyPrefix(String keyPrefix) {
        this.keyPrefix = keyPrefix;
    }

    public Duration getDefaultTtl() {
        return defaultTtl;
    }

    public void setDefaultTtl(Duration defaultTtl) {
        this.defaultTtl = defaultTtl;
    }

    public Duration getNullMarkerTtl() {
        return nullMarkerTtl;
    }

    public void setNullMarkerTtl(Duration nullMarkerTtl) {
        this.nullMarkerTtl = nullMarkerTtl;
    }

    public Duration getRebuildLockTtl() {
        return rebuildLockTtl;
    }

    public void setRebuildLockTtl(Duration rebuildLockTtl) {
        this.rebuildLockTtl = rebuildLockTtl;
    }

    public Duration getRebuildWaitTimeout() {
        return rebuildWaitTimeout;
    }

    public void setRebuildWaitTimeout(Duration rebuildWaitTimeout) {
        this.rebuildWaitTimeout = rebuildWaitTimeout;
    }

    public String getInvalidationChannel() {
        return invalidationChannel;
    }

    public void setInvalidationChannel(String invalidationChannel) {
        this.invalidationChannel = invalidationChannel;
    }

    public Map<String, Duration> getCaches() {
        return caches;
    }

    public void setCaches(Map<String, Duration> caches) {
        this.caches = caches == null ? new LinkedHashMap<>() : caches;
    }
}