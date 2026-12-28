package org.asura.pulsar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mockStatic;

import org.asura.pulsar.config.PulsarTopics;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * 启动类上的 {@code @ConfigurationPropertiesScan} 不是可选项：
 * {@link PulsarTopics} 是 record，没有它就不会被注册成 bean，注入时才发现。
 */
@DisplayName("AsuraPulsarApplication")
class AsuraPulsarApplicationTest {

    @Test
    @DisplayName("扫描配置属性类，否则 PulsarTopics 注入不到")
    void scansConfigurationProperties() {
        assertThat(AsuraPulsarApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
        assertThat(AsuraPulsarApplication.class.getAnnotation(ConfigurationPropertiesScan.class))
                .as("PulsarTopics 是 record，没有这个注解就不会成为 bean")
                .isNotNull();
    }

    @Test
    @DisplayName("启动类可被实例化：Spring Boot 把主类当配置类创建实例")
    void instantiable() {
        assertThat(new AsuraPulsarApplication()).isNotNull();
    }

    @Test
    @DisplayName("启动类与配置属性类处于可扫描的层级下")
    void packageLayout() throws Exception {
        assertThat(AsuraPulsarApplication.class.getPackageName()).isEqualTo("org.asura.pulsar");
        assertThat(PulsarTopics.class.getPackageName()).startsWith("org.asura.pulsar");
        assertThat(AsuraPulsarApplication.class.getDeclaredConstructor()).isNotNull();
    }

    /**
     * {@code main} 只有一行"委托给 SpringApplication"，但它是长驻进程入口：真调用会留下退不出的 JVM，
     * 参数错位（比如把 args 丢了）也不会有人发现。这里把静态调用钉住——主类与 args 必须原样传下去。
     */
    @Test
    @DisplayName("main 原样把主类与 args 交给 SpringApplication")
    void delegatesMainToSpringApplication() {
        String[] args = {"--spring.main.web-application-type=none"};

        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            AsuraPulsarApplication.main(args);

            spring.verify(() -> SpringApplication.run(eq(AsuraPulsarApplication.class), same(args)));
        }
    }
}