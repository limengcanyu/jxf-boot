package org.asura.configuration.processor.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 属性绑定：默认值、覆盖值、kebab-case 与 camelCase 都认。
 */
class PropertiesBindingTest {

    @Configuration
    @EnableConfigurationProperties({ProcessorProperties.class, AsyncTaskProperties.class})
    @Import(AsyncTaskConfig.class)
    static class TestConfig {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(TestConfig.class);

    @Test
    @DisplayName("配置文件为空时用 @DefaultValue 的默认值")
    void defaultsWhenNoProperty() {
        runner.run(context -> {
            ProcessorProperties processor = context.getBean(ProcessorProperties.class);
            AsyncTaskProperties task = context.getBean(AsyncTaskProperties.class);

            assertThat(processor.name()).isEqualTo("asura");
            assertThat(task.corePoolSize()).isEqualTo(10);
            assertThat(task.maxPoolSize()).isEqualTo(200);
            assertThat(task.queueCapacity()).isEqualTo(10);
            assertThat(task.threadNamePrefix()).isEqualTo("asura-");
        });
    }

    @Test
    @DisplayName("kebab-case 覆盖默认值")
    void kebabCaseOverride() {
        runner.withPropertyValues(
                        "processor.name=rock",
                        "async.task.core-pool-size=50",
                        "async.task.max-pool-size=60",
                        "async.task.queue-capacity=200",
                        "async.task.thread-name-prefix=samuro-")
                .run(context -> {
                    assertThat(context.getBean(ProcessorProperties.class).name()).isEqualTo("rock");
                    AsyncTaskProperties task = context.getBean(AsyncTaskProperties.class);
                    assertThat(task.corePoolSize()).isEqualTo(50);
                    assertThat(task.maxPoolSize()).isEqualTo(60);
                    assertThat(task.queueCapacity()).isEqualTo(200);
                    assertThat(task.threadNamePrefix()).isEqualTo("samuro-");
                });
    }

    @Test
    @DisplayName("camelCase 写法也能绑上，说明没有残留的 @Value 抢键")
    void camelCaseAlsoBinds() {
        runner.withPropertyValues("async.task.corePoolSize=7")
                .run(context -> assertThat(context.getBean(AsyncTaskProperties.class).corePoolSize())
                        .isEqualTo(7));
    }

    @Test
    @DisplayName("线程池参数来自绑定结果，不是写死的常量")
    void executorUsesBoundProperties() {
        runner.withPropertyValues(
                        "async.task.core-pool-size=3",
                        "async.task.max-pool-size=5",
                        "async.task.queue-capacity=9",
                        "async.task.thread-name-prefix=probe-")
                .run(context -> {
                    var executor = (org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor)
                            context.getBean(AsyncTaskConfig.EXECUTOR_BEAN_NAME);
                    assertThat(executor.getCorePoolSize()).isEqualTo(3);
                    assertThat(executor.getMaxPoolSize()).isEqualTo(5);
                    assertThat(executor.getThreadPoolExecutor().getQueue().remainingCapacity()).isEqualTo(9);
                    assertThat(executor.getThreadNamePrefix()).isEqualTo("probe-");
                });
    }

}