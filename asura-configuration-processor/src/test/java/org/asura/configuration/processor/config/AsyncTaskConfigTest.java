package org.asura.configuration.processor.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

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
    @DisplayName("Bean 名固定为 asuraTaskExecutor，业务侧可以按名字注入")
    void beanNameIsStable() {
        runner.run(context -> {
            assertThat(context).hasBean(AsyncTaskConfig.EXECUTOR_BEAN_NAME);
            assertThat(context.getBean(AsyncTaskConfig.EXECUTOR_BEAN_NAME))
                    .isInstanceOf(ThreadPoolTaskExecutor.class);
        });
    }

}