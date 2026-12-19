package org.asura.redisson.lock;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 拿不到锁时的异常：消息里要能看出是哪把锁、等了多久。
 *
 * <p>业务侧通常把它映射成 409 或"操作过于频繁"，所以消息里的锁名是排障的主要线索。
 */
class LockAcquisitionExceptionTest {

    @Test
    @DisplayName("消息里有锁名与等待毫秒数，且能取回锁名")
    void messageCarriesLockNameAndWaitTime() {
        LockAcquisitionException e = new LockAcquisitionException("order:pay:1", Duration.ofSeconds(2));

        assertThat(e.getMessage()).isEqualTo("获取分布式锁失败: order:pay:1，已等待 2000ms");
        assertThat(e.getLockName()).isEqualTo("order:pay:1");
    }

    @Test
    @DisplayName("waitTime 为 null 时记 -1ms，不抛 NPE")
    void nullWaitTimeIsReportedAsMinusOne() {
        LockAcquisitionException e = new LockAcquisitionException("order:pay:2", null);

        assertThat(e.getMessage()).endsWith("已等待 -1ms");
    }
}