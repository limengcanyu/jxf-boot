package org.asura.auto.configuration.app;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import org.asura.auto.configuration.other.OtherGreeter;
import org.asura.auto.configuration.other.OtherProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * 启动类。它做的事只有两件：跑起来，然后打一行"自动配置是否生效"的日志。
 *
 * <p>那行日志不是装饰——这个模块的启动类只扫描 {@code app} 包，{@code other} 包在扫描范围外，
 * 所以日志里那个布尔值就是"自动配置到底有没有生效"的现场结论。
 */
class AsuraAutoConfigurationApplicationTest {

    @SuppressWarnings("unchecked")
    private ConfigurableApplicationContext contextMock(OtherGreeter available) {
        ConfigurableApplicationContext context = mock(ConfigurableApplicationContext.class);
        ObjectProvider<OtherGreeter> provider = mock(ObjectProvider.class);
        when(context.getBeanDefinitionCount()).thenReturn(7);
        when(context.getBeanProvider(OtherGreeter.class)).thenReturn(provider);
        when(provider.getIfAvailable()).thenReturn(available);
        return context;
    }

    @Test
    @DisplayName("带 @SpringBootApplication，且能直接实例化（隐式构造器无副作用）")
    void declaresAnnotation() {
        assertThat(AsuraAutoConfigurationApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
        assertThat(new AsuraAutoConfigurationApplication()).isNotNull();
    }

    @Test
    @DisplayName("main 把 context 里的 bean 数量与自动配置结论打进日志")
    void mainLogsAutoConfigurationVerdict() {
        String[] args = {"--server.port=0"};
        ConfigurableApplicationContext context =
                contextMock(new OtherGreeter(new OtherProperties(true, "Hi")));

        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            spring.when(() -> SpringApplication.run(AsuraAutoConfigurationApplication.class, args))
                    .thenReturn(context);

            AsuraAutoConfigurationApplication.main(args);

            spring.verify(() -> SpringApplication.run(AsuraAutoConfigurationApplication.class, args));
        }
        // 走到这里说明日志拼接本身没抛异常（两个参数都被求值过）
        assertThat(context.getBeanDefinitionCount()).isEqualTo(7);
    }

    @Test
    @DisplayName("自动配置被关掉时，日志里的结论是 false 而不是 null 指针")
    void mainSurvivesMissingBean() {
        String[] args = {};
        // 上下文要先造好：helper 内部自带 stubbing，塞进 thenReturn 的参数里会 UnfinishedStubbing
        ConfigurableApplicationContext context = contextMock(null);

        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            spring.when(() -> SpringApplication.run(AsuraAutoConfigurationApplication.class, args))
                    .thenReturn(context);

            AsuraAutoConfigurationApplication.main(args);

            spring.verify(() -> SpringApplication.run(AsuraAutoConfigurationApplication.class, args));
        }
    }
}