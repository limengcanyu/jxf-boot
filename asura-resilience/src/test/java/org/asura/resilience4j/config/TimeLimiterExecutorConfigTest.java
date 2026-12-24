package org.asura.resilience4j.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code @TimeLimiter} 用的池必须是有界的、且线程名可辨认——否则出问题时 jstack 里全是
 * {@code ForkJoinPool.commonPool-worker-N}，根本认不出是谁在阻塞。
 */
class TimeLimiterExecutorConfigTest {

    @Test
    @DisplayName("池是有界的，线程名带 timelimiter- 前缀")
    void poolIsBoundedAndNamed() throws Exception {
        ExecutorService executor = new TimeLimiterExecutorConfig().timeLimiterExecutor();
        try {
            assertThat(executor).isInstanceOf(ThreadPoolExecutor.class);
            ThreadPoolExecutor pool = (ThreadPoolExecutor) executor;
            assertThat(pool.getCorePoolSize()).isEqualTo(2);
            assertThat(pool.getMaximumPoolSize()).isEqualTo(8);
            assertThat(pool.getQueue().remainingCapacity()).isEqualTo(64);

            AtomicReference<String> threadName = new AtomicReference<>();
            AtomicReference<Boolean> daemon = new AtomicReference<>();
            CountDownLatch done = new CountDownLatch(1);
            pool.submit(() -> {
                threadName.set(Thread.currentThread().getName());
                daemon.set(Thread.currentThread().isDaemon());
                done.countDown();
            });

            assertThat(done.await(2, TimeUnit.SECONDS)).isTrue();
            assertThat(threadName.get())
                    .as("线程名要能一眼看出是哪个池，别混进 ForkJoinPool.commonPool")
                    .startsWith("timelimiter-");
            assertThat(daemon.get())
                    .as("演示应用的池不能挡住 JVM 退出：删除 setDaemon(true) 后这些线程会是非 daemon 的")
                    .isTrue();
        } finally {
            executor.shutdownNow();
        }
    }
}