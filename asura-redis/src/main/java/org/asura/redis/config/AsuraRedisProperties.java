package org.asura.redis.config;

import org.asura.redis.RedisKeys;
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
        // 规则只有一份，放在 RedisKeys 里（含"不能含空格"这条）；这里换个异常类型方便配置报错定位
        try {
            return new RedisKeys(keyPrefix).prefix();
        } catch (IllegalStateException e) {
            throw new IllegalStateException("asura.redis.key-prefix 不合法: " + e.getMessage(), e);
        }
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

    /** 默认 TTL 必须至少 1 毫秒：小于 1ms 会被截断成 0，Redis 侧变成"立刻过期"。 */
    public void setDefaultTtl(Duration defaultTtl) {
        this.defaultTtl = requirePositiveMillis("asura.redis.default-ttl", defaultTtl);
    }

    public Duration getNullMarkerTtl() {
        return nullMarkerTtl;
    }

    /** 空值标记 TTL 同样不能落到 0：0 等于不缓存，防穿透直接失效。 */
    public void setNullMarkerTtl(Duration nullMarkerTtl) {
        this.nullMarkerTtl = requirePositiveMillis("asura.redis.null-marker-ttl", nullMarkerTtl);
    }

    public Duration getRebuildLockTtl() {
        return rebuildLockTtl;
    }

    /** 重建锁 TTL 必须至少 1 毫秒：0 的 SET NX PX 0 在 Redis 侧直接报错，起不到互斥作用。 */
    public void setRebuildLockTtl(Duration rebuildLockTtl) {
        this.rebuildLockTtl = requirePositiveMillis("asura.redis.rebuild-lock-ttl", rebuildLockTtl);
    }

    public Duration getRebuildWaitTimeout() {
        return rebuildWaitTimeout;
    }

    /** 等待时长可以为 0（表示"不等待，超时立刻回源"），但不能为 null 或负数。 */
    public void setRebuildWaitTimeout(Duration rebuildWaitTimeout) {
        if (rebuildWaitTimeout == null || rebuildWaitTimeout.isNegative()) {
            throw new IllegalArgumentException("asura.redis.rebuild-wait-timeout 不能为 null 或负数");
        }
        this.rebuildWaitTimeout = rebuildWaitTimeout;
    }

    public String getInvalidationChannel() {
        return invalidationChannel;
    }

    /** 频道名不能为空：空串会让 Pub/Sub 监听挂在一个无人发布的话题上，失效广播静默失效。 */
    public void setInvalidationChannel(String invalidationChannel) {
        if (invalidationChannel == null || invalidationChannel.isBlank()) {
            throw new IllegalArgumentException("asura.redis.invalidation-channel 不能为空");
        }
        this.invalidationChannel = invalidationChannel;
    }

    public Map<String, Duration> getCaches() {
        return caches;
    }

    /**
     * 按 cache 名覆盖 TTL。
     *
     * <p>逐条校验，别让 {@code order: 0s} 这种写法一路走到 {@code RedisCacheConfiguration.entryTtl(0)}：
     * 那里不会报错，只是缓存写进去立刻过期——表现为"缓存永远不命中"，很难反推到某个 YAML 值上。</p>
     */
    public void setCaches(Map<String, Duration> caches) {
        if (caches == null) {
            this.caches = new LinkedHashMap<>();
            return;
        }
        Map<String, Duration> checked = new LinkedHashMap<>();
        caches.forEach((name, ttl) ->
                checked.put(name, requirePositiveMillis("asura.redis.caches." + name, ttl)));
        this.caches = checked;
    }

    private static Duration requirePositiveMillis(String property, Duration value) {
        if (value == null || value.toMillis() <= 0) {
            throw new IllegalArgumentException(property + " 必须是大于 0 的时长（至少 1 毫秒），当前 " + value);
        }
        return value;
    }
}