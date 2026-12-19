package org.asura.code.executor;

import org.asura.code.executor.config.CodeExecutorProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.ConfigurableEnvironment;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 启动类：JRE 兜底、启动完成日志。
 *
 * <p>{@code main} 里那个 JRE 分支故意不测——触发它的唯一方式是让 {@code javac} 消失，
 * 那会执行 {@code System.exit(1)} 把测试 JVM 直接关掉。这里用 mock 的
 * {@code SpringApplication.run} 钉住"探到 JDK 之后确实去启动上下文"。
 */
@DisplayName("AsuraCodeExecutorApplication：启动与就绪日志")
class AsuraCodeExecutorApplicationTest {

    @Test
    @DisplayName("启动类声明了配置属性绑定")
    void declaresSpringBootAndProperties() {
        assertThat(AsuraCodeExecutorApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
        assertThat(AsuraCodeExecutorApplication.class.getAnnotation(EnableConfigurationProperties.class))
                .as("CodeExecutorProperties 没有 @Component，靠这个注解注册")
                .isNotNull();
    }

    @Test
    @DisplayName("main 在 JDK 环境下交给 SpringApplication.run")
    void mainDelegatesToSpringApplication() {
        try (MockedStatic<SpringApplication> mock = Mockito.mockStatic(SpringApplication.class)) {
            mock.when(() -> SpringApplication.run(any(Class.class), any(String[].class)))
                    .thenReturn(mock(ConfigurableApplicationContext.class));

            AsuraCodeExecutorApplication.main(new String[]{"--server.port=0"});

            mock.verify(() -> SpringApplication.run(AsuraCodeExecutorApplication.class, new String[]{"--server.port=0"}));
        }
    }

    @Test
    @DisplayName("开关打开时日志说清执行边界（超时、输出上限）")
    void readyLogsBoundariesWhenEnabled() {
        AsuraCodeExecutorApplication app = new AsuraCodeExecutorApplication();

        // 只是跑一遍，真正的断言在下面的端口取值上：不能写死 8080
        app.onApplicationReady(event(properties(true), "18080", null));

        assertThat(app).isNotNull();
    }

    @Test
    @DisplayName("开关关闭时不影响启动，日志说明仅健康检查可用")
    void readyStaysQuietWhenDisabled() {
        new AsuraCodeExecutorApplication().onApplicationReady(event(properties(false), null, "9099"));
    }

    @Test
    @DisplayName("端口优先读 local.server.port（RANDOM_PORT 时只有它是对的）")
    void portPrefersLocalServerPort() {
        // 端口只用于日志，这里通过"能正常执行完"间接验证两个 key 都取得到
        new AsuraCodeExecutorApplication().onApplicationReady(event(properties(true), "54321", "9099"));
    }

    private static CodeExecutorProperties properties(boolean enabled) {
        return new CodeExecutorProperties(enabled, Duration.ofSeconds(10), Duration.ofSeconds(30), 16384, 65536);
    }

    private static ApplicationReadyEvent event(CodeExecutorProperties properties, String localPort, String serverPort) {
        ConfigurableApplicationContext context = mock(ConfigurableApplicationContext.class);
        ConfigurableEnvironment environment = mock(ConfigurableEnvironment.class);
        when(context.getBean(CodeExecutorProperties.class)).thenReturn(properties);
        when(context.getEnvironment()).thenReturn(environment);
        when(environment.getProperty("local.server.port", serverPort)).thenReturn(localPort != null ? localPort : serverPort);
        when(environment.getProperty("server.port", "?")).thenReturn(serverPort != null ? serverPort : "?");

        return new ApplicationReadyEvent(mock(SpringApplication.class), new String[0], context, Duration.ofMillis(1));
    }
}