package org.asura.async.config;

import org.asura.async.tenant.TenantContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.time.Duration;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 线程池参数。
 *
 * <p>这些数字不是"随便调的"：队列必须有界、拒绝策略必须是 Abort、关闭时要等在跑的任务。
 * 任何一条被改回默认值（无界队列 + CallerRuns），线上表现就是"CPU 不高但接口越来越慢"，
 * 从监控上看不出任何异常。
 */
class AsyncExecutorConfigTest {

    private static AsyncProperties properties(int core, int max, int queue, Duration keepAlive) {
        return new AsyncProperties(
                new AsyncProperties.Pool(core, max, queue, "test-", keepAlive),
                new AsyncProperties.Downstream(Duration.ZERO, Duration.ZERO, Duration.ZERO, Duration.ofSeconds(1),
                        Duration.ofSeconds(8)));
    }

    @Test
    @DisplayName("池参数、拒绝策略、关闭行为都按约定设置")
    void executorUsesBoundedQueueAndAbortPolicy() {
        ThreadPoolTaskExecutor executor = new AsyncExecutorConfig()
                .asyncTaskExecutor(properties(2, 4, 7, Duration.ofSeconds(30)));
        executor.initialize();
        try {
            ThreadPoolExecutor pool = executor.getThreadPoolExecutor();

            assertThat(pool.getCorePoolSize()).isEqualTo(2);
            assertThat(pool.getMaximumPoolSize()).isEqualTo(4);
            assertThat(pool.getQueue().remainingCapacity()).isEqualTo(7);
            assertThat(pool.getQueue().remainingCapacity() + pool.getQueue().size()).isEqualTo(7);
            assertThat(pool.getKeepAliveTime(TimeUnit.SECONDS)).isEqualTo(30);
            assertThat(pool.getRejectedExecutionHandler()).isInstanceOf(ThreadPoolExecutor.AbortPolicy.class);
            assertThat(executor.getThreadNamePrefix()).isEqualTo("test-");
            // 这两项没有 getter（Spring 7 把 awaitTerminationSeconds 改成了 awaitTerminationMillis），
            // 只能读字段：关池时不等任务跑完，正在写的审计日志会丢
            assertThat(org.springframework.test.util.ReflectionTestUtils
                    .getField(executor, "waitForTasksToCompleteOnShutdown"))
                    .as("默认 false：删掉这行之后 replaceShutdown 不再等任务")
                    .isEqualTo(true);
            assertThat(org.springframework.test.util.ReflectionTestUtils
                    .getField(executor, "awaitTerminationMillis"))
                    .isEqualTo(10_000L);
        } finally {
            executor.shutdown();
        }
    }

    @Test
    @DisplayName("线程名前缀真的用上了——日志里靠它区分是不是异步线程")
    void threadNamePrefixIsApplied() throws Exception {
        ThreadPoolTaskExecutor executor = new AsyncExecutorConfig()
                .asyncTaskExecutor(properties(1, 1, 1, Duration.ofSeconds(30)));
        executor.initialize();
        try {
            String name = executor.submit(() -> Thread.currentThread().getName()).get(2, TimeUnit.SECONDS);

            assertThat(name).startsWith("test-");
        } finally {
            executor.shutdown();
        }
    }

    @Test
    @DisplayName("装饰器生效：提交任务时带的租户能在池线程里读到")
    void decoratorCarriesTenantIntoPool() throws Exception {
        ThreadPoolTaskExecutor executor = new AsyncExecutorConfig()
                .asyncTaskExecutor(properties(1, 1, 1, Duration.ofSeconds(30)));
        executor.initialize();
        try {
            // 先把池线程建出来，证明读到的值来自"任务快照"而不是线程创建时的继承
            executor.submit(() -> {
            }).get(2, TimeUnit.SECONDS);

            TenantContext.set("tenant-x");
            String seen = executor.submit(TenantContext::get).get(2, TimeUnit.SECONDS);

            assertThat(seen).isEqualTo("tenant-x");
        } finally {
            TenantContext.clear();
            executor.shutdown();
        }
    }

    @Test
    @DisplayName("任务会被包装成 TtlRunnable（不包装就等于裸线程，上下文传不过去）")
    void tasksAreWrappedByDecorator() {
        TenantTaskDecoratorProbe probe = new TenantTaskDecoratorProbe();

        Runnable decorated = probe.decorateForTest();

        assertThat(decorated.getClass().getName()).contains("TtlRunnable");
    }

    private static final class TenantTaskDecoratorProbe {
        private final org.asura.async.tenant.TenantTaskDecorator decorator =
                new org.asura.async.tenant.TenantTaskDecorator();

        Runnable decorateForTest() {
            return decorator.decorate(() -> {
            });
        }
    }
}
