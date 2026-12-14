package org.asura.completablefuture.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 执行器参数是"约定"而不是"实现细节"：队列改成无界、拒绝策略改成 AbortPolicy，
 * 系统在压力下就不是反压而是 OOM 或丢任务。这里把这几条钉死。
 */
class AsyncExecutorConfigTest {

    private final AsyncExecutorConfig config = new AsyncExecutorConfig();

    @Test
    @DisplayName("虚拟线程执行器提交的任务确实跑在虚拟线程上")
    void virtualThreadExecutorUsesVirtualThreads() throws Exception {
        ExecutorService executor = config.virtualThreadExecutor();
        try {
            Future<Boolean> future = executor.submit(() -> Thread.currentThread().isVirtual());
            assertThat(future.get()).isTrue();
        } finally {
            executor.close();
        }
    }

    @Test
    @DisplayName("平台线程池：核心 8、最大 32、队列 200、压力反压给调用方")
    void ioExecutorIsBoundedAndBackPressures() {
        ThreadPoolExecutor executor = (ThreadPoolExecutor) config.ioExecutor();
        try {
            assertThat(executor.getCorePoolSize()).isEqualTo(8);
            assertThat(executor.getMaximumPoolSize()).isEqualTo(32);
            // 队列必须有界，否则 maximumPoolSize 永远用不上
            assertThat(executor.getQueue().remainingCapacity()).isEqualTo(200);
            assertThat(executor.getRejectedExecutionHandler())
                    .isInstanceOf(ThreadPoolExecutor.CallerRunsPolicy.class);
            assertThat(executor.getKeepAliveTime(java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(60);
        } finally {
            executor.shutdown();
        }
    }

    @Test
    @DisplayName("平台线程池的线程名带序号、且是守护线程")
    void ioExecutorNamesAndDaemonizesThreads() throws Exception {
        ThreadPoolExecutor executor = (ThreadPoolExecutor) config.ioExecutor();
        try {
            Future<String> name = executor.submit(() -> Thread.currentThread().getName());
            Future<Boolean> daemon = executor.submit(() -> Thread.currentThread().isDaemon());

            assertThat(name.get()).startsWith("asura-io-");
            // 守护线程：应用关闭时不该被这个池拖住（destroyMethod = shutdown 只管优雅停机）
            assertThat(daemon.get()).isTrue();
        } finally {
            executor.shutdown();
        }
    }
}