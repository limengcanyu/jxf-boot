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

    /**
     * 等待时间必须是正数。
     *
     * <p>负值会被 {@code DistributedLockService.toMillis} 归一成 -1，而 Redisson 拿到 -1 的等待时间
     * 等于"只尝试一次"——配置写错的人以为在等 3 秒，其实一次拿不到就失败。null 同理，
     * 会让 {@code tryLock(name)} 静默失去等待语义。</p>
     */
    public void setWaitTime(Duration waitTime) {
        if (waitTime == null || waitTime.isNegative()) {
            throw new IllegalArgumentException("asura.lock.wait-time 不能为 null 或负数，当前 " + waitTime);
        }
        this.waitTime = waitTime;
    }

    public long getLeaseTimeSeconds() {
        return leaseTimeSeconds;
    }

    public void setLeaseTimeSeconds(long leaseTimeSeconds) {
        this.leaseTimeSeconds = leaseTimeSeconds;
    }

    /**
     * 换算成 {@link Duration}，-1 秒保持为 -1 毫秒。
     *
     * <p>注意 Redisson 的语义：租期 {@code <= 0} 都会退化成"用 internalLockLeaseTime（默认 30s）+ 看门狗续期"，
     * 所以配 0 和配 -1 是一回事。想真正限制锁的存活时间，必须给正数，并且要大于业务最长耗时。</p>
     */
    public Duration leaseTime() {
        return leaseTimeSeconds < 0 ? Duration.ofMillis(-1) : Duration.ofSeconds(leaseTimeSeconds);
    }

    public String getKeyPrefix() {
        return keyPrefix;
    }

    /** 前缀不能为空：空串会让 key 变成 {@code ":xxx"}，null 会变成字面量 {@code "null:xxx"}，两者都会撞库。 */
    public void setKeyPrefix(String keyPrefix) {
        if (keyPrefix == null || keyPrefix.isBlank()) {
            throw new IllegalArgumentException("asura.lock.key-prefix 不能为空");
        }
        this.keyPrefix = keyPrefix;
    }
}