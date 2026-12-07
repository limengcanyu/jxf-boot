package org.asura.redisson.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 分布式锁默认参数。
 *
 * <p>{@code leaseTime} 默认 {@code -1}：交给 Redisson 的看门狗每 10 秒续期一次，
 * 只要持有线程还活着锁就不会过期——这是最容易出错的地方（自己写定时续期容易续丢）。</p>
 */
@ConfigurationProperties(prefix = "asura.lock")
public class AsuraLockProperties {

    /** 获取锁的最长等待时间，超过即放弃。 */
    private Duration waitTime = Duration.ofSeconds(3);

    /** 锁租期（秒）；-1 表示启用看门狗自动续期。用秒而不是 Duration，避免 -1s 这种负值解析歧义。 */
    private long leaseTimeSeconds = -1;

    /** key 前缀，多应用共用 Redis 时隔离。 */
    private String keyPrefix = "asura:lock";

    public Duration getWaitTime() {
        return waitTime;
    }

    public void setWaitTime(Duration waitTime) {
        this.waitTime = waitTime;
    }

    public long getLeaseTimeSeconds() {
        return leaseTimeSeconds;
    }

    public void setLeaseTimeSeconds(long leaseTimeSeconds) {
        this.leaseTimeSeconds = leaseTimeSeconds;
    }

    /** 换算成 {@link Duration}，-1 秒保持为 -1 毫秒。 */
    public Duration leaseTime() {
        return leaseTimeSeconds < 0 ? Duration.ofMillis(-1) : Duration.ofSeconds(leaseTimeSeconds);
    }

    public String getKeyPrefix() {
        return keyPrefix;
    }

    public void setKeyPrefix(String keyPrefix) {
        this.keyPrefix = keyPrefix;
    }
}