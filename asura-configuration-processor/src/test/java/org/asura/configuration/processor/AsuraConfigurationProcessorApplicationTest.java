package org.asura.configuration.processor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mockStatic;

import org.asura.configuration.processor.config.AsyncTaskProperties;
import org.asura.configuration.processor.config.ProcessorProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

/**
 * 启动类：注解与"属性类是被显式注册的"这一约定。
 *
 * <p>属性类不加 {@code @Component}，靠 {@code @EnableConfigurationProperties} 注册。
 * 一旦有人把它改成组件扫描，绑定时机就变了——这里钉住注册方式本身。
 */
class AsuraConfigurationProcessorApplicationTest {

    @Test
    @DisplayName("带 @SpringBootApplication 且能直接实例化")
    void declaresAnnotation() {
        assertThat(AsuraConfigurationProcessorApplication.class.getAnnotation(SpringBootApplication.class))
                .isNotNull();
        assertThat(new AsuraConfigurationProcessorApplication()).isNotNull();
    }

    @Test
    @DisplayName("@EnableConfigurationProperties 显式注册了两个属性类")
    void registersPropertiesExplicitly() {
        EnableConfigurationProperties annotation =
                AsuraConfigurationProcessorApplication.class.getAnnotation(EnableConfigurationProperties.class);

        assertThat(annotation).isNotNull();
        assertThat(annotation.value()).containsExactlyInAnyOrder(ProcessorProperties.class, AsyncTaskProperties.class);
    }

    @Test
    @DisplayName("main 委托给 SpringApplication.run")
    void delegatesMainToSpringApplication() {
        String[] args = {"--server.port=0"};

        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            AsuraConfigurationProcessorApplication.main(args);

            spring.verify(() -> SpringApplication.run(
                    eq(AsuraConfigurationProcessorApplication.class), same(args)));
        }
    }
}