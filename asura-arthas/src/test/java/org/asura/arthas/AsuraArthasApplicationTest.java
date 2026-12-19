package org.asura.arthas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mockStatic;

import java.util.Arrays;

import org.asura.arthas.config.ArthasSettings;
import org.asura.arthas.config.DemoProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

/**
 * 启动类。
 *
 * <p>{@code @EnableConfigurationProperties} 里漏一个类，症状不是启动失败，而是注入点报
 * "找不到 XXX Bean"——所以把两个 record 都断言进去。
 */
class AsuraArthasApplicationTest {

    @Test
    @DisplayName("带 @SpringBootApplication，并把两个配置 record 都登记上")
    void enablesBothConfigurationProperties() {
        assertThat(AsuraArthasApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();

        EnableConfigurationProperties annotation =
                AsuraArthasApplication.class.getAnnotation(EnableConfigurationProperties.class);
        assertThat(annotation).isNotNull();
        assertThat(Arrays.asList(annotation.value()))
                .containsExactlyInAnyOrder(ArthasSettings.class, DemoProperties.class);
    }

    @Test
    @DisplayName("默认构造器可见且无副作用")
    void constructorHasNoSideEffects() {
        assertThat(new AsuraArthasApplication()).isNotNull();
    }

    @Test
    @DisplayName("main 委托给 SpringApplication.run，主类与 args 原样传下去")
    void delegatesMainToSpringApplication() {
        String[] args = {"--server.port=0"};

        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            AsuraArthasApplication.main(args);

            spring.verify(() -> SpringApplication.run(eq(AsuraArthasApplication.class), same(args)));
        }
    }
}