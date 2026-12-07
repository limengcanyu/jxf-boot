package org.asura.redisson.lock;

import java.time.Duration;

/**
 * 拿不到锁时抛出。业务侧通常映射为 HTTP 409 或"操作过于频繁，请稍后重试"。
 */
public class LockAcquisitionException extends RuntimeException {

    private final String lockName;

    public LockAcquisitionException(String lockName, Duration waitTime) {
        super("获取分布式锁失败: " + lockName + "，已等待 " + (waitTime == null ? -1 : waitTime.toMillis()) + "ms");
        this.lockName = lockName;
    }

    public String getLockName() {
        return lockName;
    }
}