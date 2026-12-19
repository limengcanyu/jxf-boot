package org.asura.redisson.lock;

import org.asura.redisson.config.AsuraLockProperties;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * 分布式锁的统一入口。业务代码不要直接 {@code redissonClient.getLock(...)}，
 * 否则解锁、续期、key 前缀三件事会在每个地方各写一遍，迟早出错。
 *
 * <p>三条硬规则：</p>
 * <ol>
 *   <li><b>必须 try/finally 解锁</b>，且解锁前确认 {@code isHeldByCurrentThread()}；
 *       否则前一个线程超时释放后，后一个线程的锁会被误删。</li>
 *   <li><b>leaseTime 传 -1 用看门狗</b>：业务耗时不可控时不要拍一个固定租期，
 *       拍短了业务没跑完锁就没了，拍长了实例宕机后要等很久。</li>
 *   <li><b>锁只保护"临界区"</b>：锁内不要做 HTTP 调用、不要等用户输入，否则等于把并发度降到 1。</li>
 * </ol>
 */
@Service
public class DistributedLockService {

    private final RedissonClient redissonClient;
    private final AsuraLockProperties properties;

    public DistributedLockService(RedissonClient redissonClient, AsuraLockProperties properties) {
        this.redissonClient = redissonClient;
        this.properties = properties;
    }

    /** 使用配置里的默认等待时间与租期。 */
    public boolean tryLock(String name) {
        return tryLock(name, properties.getWaitTime(), properties.leaseTime());
    }

    /**
     * 尝试加锁，不阻塞超过 {@code waitTime}。
     *
     * @param leaseTime 租期；传 {@link Duration#ofSeconds(long) ofSeconds(-1)} 表示启用看门狗
     * @return 是否拿到锁；拿到后<b>必须</b>调用 {@link #unlock(String)}
     */
    public boolean tryLock(String name, Duration waitTime, Duration leaseTime) {
        RLock lock = lock(name);
        try {
            return lock.tryLock(toMillis(waitTime), toMillis(leaseTime), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** 仅释放当前线程持有的锁；不是持有者时静默返回，避免误删别人的锁。 */
    public void unlock(String name) {
        RLock lock = lock(name);
        if (lock.isHeldByCurrentThread()) {
            lock.unlock();
        }
    }

    /** 拿不到锁即抛 {@link LockAcquisitionException}，适合"重复请求必须失败"的场景。 */
    public <T> T execute(String name, Duration waitTime, Duration leaseTime, Supplier<T> action) {
        if (!tryLock(name, waitTime, leaseTime)) {
            throw new LockAcquisitionException(name, waitTime);
        }
        try {
            return action.get();
        } finally {
            unlock(name);
        }
    }

    public <T> T execute(String name, Supplier<T> action) {
        return execute(name, properties.getWaitTime(), properties.leaseTime(), action);
    }

    public void execute(String name, Runnable action) {
        execute(name, properties.getWaitTime(), properties.leaseTime(), () -> {
            action.run();
            return null;
        });
    }

    /** 当前线程持有次数，用于验证可重入。 */
    public int holdCount(String name) {
        return lock(name).getHoldCount();
    }

    public RLock lock(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("锁名称不能为空");
        }
        return redissonClient.getLock(properties.getKeyPrefix() + ":" + name);
    }

    private long toMillis(Duration duration) {
        // Redisson 只认 -1 作为“启用看门狗”，任何负数租期都归一成 -1：
        // Duration.ofSeconds(-1).toMillis() 是 -1000，直接传下去看门狗不会生效
        if (duration == null || duration.isNegative()) {
            return -1;
        }
        return duration.toMillis();
    }
}