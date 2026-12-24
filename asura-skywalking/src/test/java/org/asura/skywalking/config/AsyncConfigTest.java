package org.asura.skywalking.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * 异步线程池：每个参数都要断言到，否则删掉一行 setter 测试照样绿。
 *
 * <p>这里的断言不只是"配置值回读"——线程名与守护标记要真的从 {@link ThreadFactory} 造一个线程出来看，
 * 因为 {@code ThreadPoolTaskExecutor} 自己也会按 prefix 命名，只看 prefix 分不清是自己写的工厂还是框架兜的。
 */
class AsyncConfigTest {

    @Test
    @DisplayName("线程池参数逐个钉住：核心/最大/队列/存活/前缀/拒绝策略/关闭等待，且真的 initialize")
    void configuresPoolSizes() {
        ThreadPoolTaskExecutor executor = new AsyncConfig().asyncTaskExecutor();
        try {
            assertThat(executor).isNotNull();
            assertThat(executor.getCorePoolSize()).isEqualTo(2);
            assertThat(executor.getMaxPoolSize()).isEqualTo(5);
            assertThat(executor.getQueueCapacity()).isEqualTo(100);
            assertThat(executor.getKeepAliveSeconds()).isEqualTo(60);
            assertThat(ReflectionTestUtils.getField(executor, "threadNamePrefix")).isEqualTo("async-task-");
            // initialize() 没调用时 getThreadPoolExecutor() 直接抛 IllegalStateException：
            // 容器关闭时就不会 shutdown，任务和线程全留在那里
            assertThat(executor.getThreadPoolExecutor()).isNotNull();
            assertThat(executor.getThreadPoolExecutor().getRejectedExecutionHandler())
                    .isInstanceOf(ThreadPoolExecutor.CallerRunsPolicy.class);
            // 只在子类里可读的关闭配置，用反射取字段
            assertThat(ReflectionTestUtils.getField(executor, "waitForTasksToCompleteOnShutdown"))
                    .isEqualTo(Boolean.TRUE);
            assertThat(ReflectionTestUtils.getField(executor, "awaitTerminationMillis")).isEqualTo(10_000L);
        } finally {
            executor.shutdown();
        }
    }

    @Test
    @DisplayName("线程工厂：自增命名从 1 开始、守护线程，不再用已废弃的 Thread.getId()")
    void threadFactoryNamesSequentiallyAndSetsDaemon() {
        ThreadPoolTaskExecutor executor = new AsyncConfig().asyncTaskExecutor();
        try {
            ThreadFactory factory = (ThreadFactory) ReflectionTestUtils.getField(executor, "threadFactory");
            assertThat(factory).as("必须用自己的线程工厂，框架默认工厂不设 daemon").isNotNull();

            Thread first = factory.newThread(() -> { });
            Thread second = factory.newThread(() -> { });
            assertThat(first).isNotNull();
            assertThat(first.getName()).isEqualTo("async-task-1");
            assertThat(first.isDaemon()).isTrue();
            assertThat(second.getName()).isEqualTo("async-task-2");
        } finally {
            executor.shutdown();
        }
    }
}