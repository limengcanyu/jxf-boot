package org.asura.redisson.lock;

import org.asura.redisson.config.AsuraLockProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;

import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 分布式锁入口，不连 Redis。
 *
 * <p>三条规则都在这里钉住：key 必须带前缀（多应用共用 Redis 时靠它隔离）；
 * 只有当前线程持有才解锁（否则会误删别人的锁）；租期 -1 必须原样传下去（交给看门狗续期）。
 */
class DistributedLockServiceTest {

    private final RedissonClient redissonClient = mock(RedissonClient.class);
    private final RLock lock = mock(RLock.class);
    private final AsuraLockProperties properties = new AsuraLockProperties();

    private final DistributedLockService service = new DistributedLockService(redissonClient, properties);

    private void stubLock() {
        when(redissonClient.getLock("asura:lock:job")).thenReturn(lock);
    }

    @Test
    @DisplayName("key 必须带配置前缀，锁名空直接拒")
    void keyUsesPrefix() {
        stubLock();
        service.lock("job");
        verify(redissonClient).getLock("asura:lock:job");

        assertThatThrownBy(() -> service.lock("  "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("锁名称");
        assertThatThrownBy(() -> service.lock(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("tryLock 把等待时间与租期换算成毫秒传下去，-1 表示看门狗")
    void tryLockPassesDurations() throws InterruptedException {
        stubLock();
        when(lock.tryLock(500L, -1L, TimeUnit.MILLISECONDS)).thenReturn(true);

        boolean acquired = service.tryLock("job", Duration.ofMillis(500), Duration.ofSeconds(-1));

        assertThat(acquired).isTrue();
    }

    @Test
    @DisplayName("没有默认等待时间时，无参 tryLock 用配置值")
    void tryLockUsesDefaults() throws InterruptedException {
        stubLock();
        properties.setWaitTime(Duration.ofMillis(1200));
        properties.setLeaseTimeSeconds(8);
        when(lock.tryLock(1200L, 8000L, TimeUnit.MILLISECONDS)).thenReturn(false);

        assertThat(service.tryLock("job")).isFalse();
    }

    @Test
    @DisplayName("无参 tryLock 拿到锁时要返回 true——只断言 false 的话，把整个方法写成 return false 也绿")
    void tryLockWithDefaultsReturnsTrueWhenAcquired() throws InterruptedException {
        stubLock();
        when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.MILLISECONDS))).thenReturn(true);

        assertThat(service.tryLock("job")).isTrue();
    }

    @Test
    @DisplayName("等待被中断：恢复中断标记并返回 false，不把 InterruptedException 抛给上层")
    void interruptedReturnsFalse() throws InterruptedException {
        stubLock();
        when(lock.tryLock(0L, -1L, TimeUnit.MILLISECONDS)).thenThrow(new InterruptedException("stop"));
        Thread.interrupted();

        boolean acquired = service.tryLock("job", Duration.ZERO, null);

        assertThat(acquired).isFalse();
        assertThat(Thread.currentThread().isInterrupted()).isTrue();
        Thread.interrupted();
    }

    @Test
    @DisplayName("只有当前线程持有才解锁，避免超时释放后误删别人的锁")
    void unlockOnlyWhenHeld() {
        stubLock();
        when(lock.isHeldByCurrentThread()).thenReturn(false);
        service.unlock("job");
        verify(lock, never()).unlock();

        when(lock.isHeldByCurrentThread()).thenReturn(true);
        service.unlock("job");
        verify(lock).unlock();
    }

    @Test
    @DisplayName("execute 拿不到锁抛 LockAcquisitionException，动作不执行")
    void executeThrowsWhenLocked() throws InterruptedException {
        stubLock();
        when(lock.tryLock(100L, -1L, TimeUnit.MILLISECONDS)).thenReturn(false);
        AtomicBoolean ran = new AtomicBoolean();

        assertThatThrownBy(() -> service.execute("job", Duration.ofMillis(100), Duration.ofSeconds(-1),
                () -> ran.getAndSet(true)))
                .isInstanceOf(LockAcquisitionException.class)
                .hasMessageContaining("job");
        assertThat(ran).isFalse();
    }

    @Test
    @DisplayName("execute 正常路径：返回动作结果，并在 finally 释放锁")
    void executeRunsAndReleases() throws InterruptedException {
        stubLock();
        when(lock.tryLock(anyLong(), eq(-1L), eq(TimeUnit.MILLISECONDS))).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);

        String result = service.execute("job", () -> "ok");

        assertThat(result).isEqualTo("ok");
        verify(lock).unlock();
    }

    @Test
    @DisplayName("动作抛异常时锁照样释放，不把锁漏在 Redis 里")
    void executeReleasesOnFailure() throws InterruptedException {
        stubLock();
        when(lock.tryLock(anyLong(), eq(-1L), eq(TimeUnit.MILLISECONDS))).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);

        assertThatThrownBy(() -> service.execute("job", () -> {
            throw new IllegalStateException("boom");
        })).isInstanceOf(IllegalStateException.class);

        verify(lock).unlock();
    }

    @Test
    @DisplayName("Runnable 版本同样先加锁再执行")
    void executeRunnable() throws InterruptedException {
        stubLock();
        when(lock.tryLock(anyLong(), eq(-1L), eq(TimeUnit.MILLISECONDS))).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        AtomicBoolean ran = new AtomicBoolean();

        service.execute("job", () -> ran.set(true));

        assertThat(ran).isTrue();
        verify(lock).unlock();
    }

    @Test
    @DisplayName("holdCount 直接读锁的可重入次数")
    void holdCount() {
        stubLock();
        when(lock.getHoldCount()).thenReturn(2);

        assertThat(service.holdCount("job")).isEqualTo(2);
    }

    private static long anyLong() {
        return org.mockito.ArgumentMatchers.anyLong();
    }
}