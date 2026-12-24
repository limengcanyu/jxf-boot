package org.asura.configuration.processor.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.task.TaskExecutionAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 线程池真的按配置跑：参数一致，线程名带前缀。
 */
class AsyncTaskConfigTest {

    @Configuration
    @EnableConfigurationProperties(AsyncTaskProperties.class)
    @Import(AsyncTaskConfig.class)
    static class TestConfig {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(TestConfig.class);

    @Test
    @DisplayName("任务跑在以配置前缀命名的线程上")
    void taskRunsOnPrefixedThread() {
        runner.withPropertyValues(
                        "async.task.core-pool-size=2",
                        "async.task.max-pool-size=4",
                        "async.task.thread-name-prefix=check-")
                .run(context -> {
                    ThreadPoolTaskExecutor executor =
                            context.getBean(AsyncTaskConfig.EXECUTOR_BEAN_NAME, ThreadPoolTaskExecutor.class);

                    String threadName = executor.submit(() -> Thread.currentThread().getName())
                            .get(5, TimeUnit.SECONDS);

                    assertThat(threadName).startsWith("check-");
                });
    }

    @Test
    @DisplayName("关闭时要把在跑的任务等完：这个开关没有 getter，只能读字段确认没被删掉")
    void shutdownWaitsForRunningTasks() {
        runner.run(context -> {
            ThreadPoolTaskExecutor executor =
                    context.getBean(AsyncTaskConfig.EXECUTOR_BEAN_NAME, ThreadPoolTaskExecutor.class);

            assertThat(ReflectionTestUtils.getField(executor, "waitForTasksToCompleteOnShutdown"))
                    .as("false 时容器一关就把任务拦腰截断")
                    .isEqualTo(Boolean.TRUE);
            assertThat(ReflectionTestUtils.getField(executor, "awaitTerminationMillis"))
                    .isEqualTo(10_000L);
        });
    }

    @Test
    @DisplayName("Bean 名固定为 asuraTaskExecutor，业务侧可以按名字注入")
    void beanNameIsStable() {
        runner.run(context -> {
            assertThat(context).hasBean(AsyncTaskConfig.EXECUTOR_BEAN_NAME);
            assertThat(context.getBean(AsyncTaskConfig.EXECUTOR_BEAN_NAME))
                    .isInstanceOf(ThreadPoolTaskExecutor.class);
        });
    }

    @Test
    @DisplayName("这个池会顶掉 Boot 的 applicationTaskExecutor，spring.task.execution.* 从此不生效")
    void bootDefaultExecutorIsReplaced() {
        // TaskExecutionAutoConfiguration 的 applicationTaskExecutor 带
        // @ConditionalOnMissingBean(Executor.class)：容器里只要有一个 Executor，它就不建。
        // 不是缺陷，但必须钉住——否则有人配了 spring.task.execution.pool.core-size 却发现没反应。
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(TaskExecutionAutoConfiguration.class))
                .withUserConfiguration(TestConfig.class)
                .withPropertyValues("spring.task.execution.pool.core-size=7")
                .run(context -> {
                    assertThat(context).hasSingleBean(Executor.class);
                    assertThat(context).hasBean(AsyncTaskConfig.EXECUTOR_BEAN_NAME);
                    assertThat(context).doesNotHaveBean("applicationTaskExecutor");
                    ThreadPoolTaskExecutor executor =
                            context.getBean(AsyncTaskConfig.EXECUTOR_BEAN_NAME, ThreadPoolTaskExecutor.class);
                    assertThat(executor.getCorePoolSize())
                            .as("spring.task.execution.* 被完全忽略，线程数只认 async.task.*")
                            .isEqualTo(10);
                });
    }

}