package org.asura.disruptor;

import com.lmax.disruptor.RingBuffer;
import com.lmax.disruptor.dsl.Disruptor;
import org.asura.disruptor.config.DisruptorProperties;
import org.asura.disruptor.event.MessageEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ConfigurableApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mockStatic;

/**
 * 上下文装配与启动入口。
 *
 * <p>这里要验的不是"能起来"，而是三个装配决定：
 * {@code Disruptor} 由容器管生命周期（{@code destroyMethod = shutdown}）、
 * {@code RingBuffer} 是同一个环、配置项绑定生效。
 */
@SpringBootTest
class AsuraDisruptorApplicationTest {

    @Autowired
    private ConfigurableApplicationContext context;

    @Autowired
    private Disruptor<MessageEvent> disruptor;

    @Autowired
    private RingBuffer<MessageEvent> ringBuffer;

    @Test
    @DisplayName("Disruptor 与 RingBuffer 是同一个环，配置项绑定到 buffer-size")
    void disruptorAndRingBufferAreSameInstance() {
        assertThat(ringBuffer).isSameAs(disruptor.getRingBuffer());
        assertThat(context.getBean(DisruptorProperties.class).getBufferSize()).isEqualTo(1024);
        assertThat(disruptor.getBufferSize()).isEqualTo(1024);
    }

    @Test
    @DisplayName("Disruptor bean 声明了 destroyMethod=shutdown，否则关应用时消费线程不退出")
    void shutdownIsDestroyMethod() {
        assertThat(context.getBeanFactory().getBeanDefinition("messageDisruptor").getDestroyMethodName())
                .isEqualTo("shutdown");
    }

    @Test
    @DisplayName("带 @SpringBootApplication，且能直接实例化")
    void declaresAnnotation() {
        assertThat(AsuraDisruptorApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
        assertThat(new AsuraDisruptorApplication()).isNotNull();
    }

    @Test
    @DisplayName("main 只做一件事：委托给 SpringApplication.run")
    void mainDelegatesToSpringApplication() {
        String[] args = {"--server.port=0"};

        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            AsuraDisruptorApplication.main(args);

            spring.verify(() -> SpringApplication.run(eq(AsuraDisruptorApplication.class), same(args)));
        }
    }

}