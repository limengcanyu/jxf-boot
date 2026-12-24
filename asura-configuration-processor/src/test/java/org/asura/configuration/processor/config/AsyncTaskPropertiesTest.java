package org.asura.configuration.processor.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 四个参数在绑定阶段就校验掉，报错要能指名是哪个键、实际值多少。
 *
 * <p>不校验的后果实测过：{@code queue-capacity=-1} 能正常启动——{@code ThreadPoolTaskExecutor}
 * 把负数当 0 处理，队列静默变成 {@code SynchronousQueue}；另外三个越界值虽然会启动失败，
 * 但抛的是 {@code maximumPoolSize must be positive} 这种英文，既不说键名也不带实际值。</p>
 */
class AsyncTaskPropertiesTest {

    @Configuration
    @EnableConfigurationProperties(AsyncTaskProperties.class)
    static class OnlyProperties {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(OnlyProperties.class);

    @Test
    @DisplayName("默认值全部合法，构造器不拦")
    void defaultsAreValid() {
        runner.run(context -> {
            AsyncTaskProperties properties = context.getBean(AsyncTaskProperties.class);
            assertThat(properties.corePoolSize()).isEqualTo(10);
            assertThat(properties.maxPoolSize()).isEqualTo(200);
            assertThat(properties.queueCapacity()).isEqualTo(10);
            assertThat(properties.threadNamePrefix()).isEqualTo("asura-");
        });
    }

    @Test
    @DisplayName("core-pool-size=0 是合法配置：不留常驻线程，来一个任务才建一个")
    void zeroCorePoolSizeIsAllowed() {
        runner.withPropertyValues("async.task.core-pool-size=0", "async.task.max-pool-size=5")
                .run(context -> assertThat(context.getBean(AsyncTaskProperties.class).corePoolSize())
                        .isZero());
    }

    @Test
    @DisplayName("queue-capacity=0 是合法配置：不排队，直接扩到 max-pool-size")
    void zeroQueueIsAllowed() {
        runner.withPropertyValues("async.task.queue-capacity=0")
                .run(context -> assertThat(context.getBean(AsyncTaskProperties.class).queueCapacity())
                        .isZero());
    }

    @Test
    @DisplayName("queue-capacity 为负数直接失败，而不是静默变成无队列")
    void negativeQueueCapacityFails() {
        runner.withPropertyValues("async.task.queue-capacity=-1")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .rootCause()
                            .hasMessageContaining("async.task.queue-capacity")
                            .hasMessageContaining("-1");
                });
    }

    @Test
    @DisplayName("core-pool-size 为负数，报错点名键与实际值")
    void negativeCorePoolSizeFails() {
        runner.withPropertyValues("async.task.core-pool-size=-3")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .rootCause()
                            .hasMessageContaining("async.task.core-pool-size")
                            .hasMessageContaining("-3");
                });
    }

    @Test
    @DisplayName("max-pool-size 为 0 直接失败")
    void zeroMaxPoolSizeFails() {
        runner.withPropertyValues("async.task.max-pool-size=0")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .rootCause()
                            .hasMessageContaining("async.task.max-pool-size")
                            .hasMessageContaining("必须大于 0");
                });
    }

    @Test
    @DisplayName("max-pool-size 小于 core-pool-size，两个键都出现在消息里")
    void maxSmallerThanCoreFails() {
        runner.withPropertyValues("async.task.core-pool-size=10", "async.task.max-pool-size=5")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .rootCause()
                            .hasMessageContaining("async.task.max-pool-size（5）")
                            .hasMessageContaining("async.task.core-pool-size（10）");
                });
    }

    @Test
    @DisplayName("direct 构造出来的对象同样受校验，不依赖绑定层")
    void validationIsNotBindingOnly() {
        assertThatThrownBy(() -> new AsyncTaskProperties(1, 1, -1, "x-"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("queue-capacity");
        assertThatThrownBy(() -> new AsyncTaskProperties(1, 1, 0, " "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("thread-name-prefix");
        assertThatThrownBy(() -> new AsyncTaskProperties(1, 1, 0, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("thread-name-prefix");
    }

}