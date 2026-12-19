package org.asura.redisson.lock;

import org.asura.test.container.AbstractRedisIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 分布式锁的真实语义：互斥、超时失败、可重入、异常释放。
 */
@SpringBootTest
class DistributedLockIT extends AbstractRedisIntegrationTest {

    @Autowired
    private DistributedLockService lockService;

    @Test
    @DisplayName("并发执行时临界区不会重叠")
    void shouldSerializeConcurrentAccess() throws Exception {
        String lockName = "it-" + UUID.randomUUID();
        int threads = 4;
        AtomicInteger concurrent = new AtomicInteger();
        AtomicInteger maxConcurrent = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await(2, TimeUnit.SECONDS);
                    lockService.execute(lockName, Duration.ofSeconds(5), Duration.ofSeconds(-1), () -> {
                        int now = concurrent.incrementAndGet();
                        maxConcurrent.accumulateAndGet(now, Math::max);
                        try {
                            Thread.sleep(50);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        } finally {
                            concurrent.decrementAndGet();
                        }
                        return null;
                    });
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get(15, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(maxConcurrent.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("等待超时拿不到锁时抛出异常")
    void shouldTimeoutWhenLockHeld() throws Exception {
        String lockName = "it-" + UUID.randomUUID();
        CountDownLatch holderReady = new CountDownLatch(1);
        CountDownLatch releaseHolder = new CountDownLatch(1);

        Thread holder = new Thread(() -> lockService.execute(lockName, Duration.ofSeconds(1), Duration.ofMillis(-1), () -> {
            holderReady.countDown();
            try {
                releaseHolder.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return null;
        }));
        holder.start();
        try {
            assertThat(holderReady.await(5, TimeUnit.SECONDS)).isTrue();

            assertThat(lockService.tryLock(lockName, Duration.ofMillis(200), Duration.ofSeconds(-1))).isFalse();
            assertThatThrownBy(() -> lockService.execute(lockName, Duration.ofMillis(100), Duration.ofSeconds(-1),
                    () -> "never"))
                    .isInstanceOf(LockAcquisitionException.class);
        } finally {
            releaseHolder.countDown();
            holder.join(5000);
        }
    }

    @Test
    @DisplayName("同一线程可重入，持有次数递增")
    void shouldBeReentrant() {
        String lockName = "it-" + UUID.randomUUID();

        lockService.tryLock(lockName, Duration.ZERO, Duration.ofSeconds(10));
        try {
            assertThat(lockService.tryLock(lockName, Duration.ZERO, Duration.ofSeconds(10))).isTrue();
            assertThat(lockService.holdCount(lockName)).isEqualTo(2);
            lockService.unlock(lockName);
            assertThat(lockService.holdCount(lockName)).isEqualTo(1);
        } finally {
            lockService.unlock(lockName);
        }
        assertThat(lockService.holdCount(lockName)).isZero();
    }

    @Test
    @DisplayName("业务抛异常时锁被释放，后续可以再次获取")
    void shouldReleaseOnException() {
        String lockName = "it-" + UUID.randomUUID();

        assertThatThrownBy(() -> lockService.execute(lockName, () -> {
            throw new IllegalStateException("boom");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(lockService.tryLock(lockName, Duration.ZERO, Duration.ofSeconds(5))).isTrue();
        lockService.unlock(lockName);
    }
}