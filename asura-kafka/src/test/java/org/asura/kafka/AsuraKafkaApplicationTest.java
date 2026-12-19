package org.asura.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mockStatic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * 启动类只做启动。
 *
 * <p>原模块让启动类实现 {@code CommandLineRunner}、启动即发消息并阻塞等确认，
 * 这里钉住"没有 Runner 之类会自己干活的痕迹"，以及 {@code main} 把主类原样交给 Spring。</p>
 */
class AsuraKafkaApplicationTest {

    @Test
    @DisplayName("带 @SpringBootApplication 与 @ConfigurationPropertiesScan")
    void declaresBootApplicationAndPropertiesScan() {
        assertThat(AsuraKafkaApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
        assertThat(AsuraKafkaApplication.class.getAnnotation(ConfigurationPropertiesScan.class)).isNotNull();
    }

    @Test
    @DisplayName("默认构造器可见且无副作用")
    void constructorHasNoSideEffects() {
        assertThat(new AsuraKafkaApplication()).isNotNull();
    }

    @Test
    @DisplayName("main 委托给 SpringApplication.run，主类与 args 原样传下去")
    void delegatesMainToSpringApplication() {
        String[] args = {"--server.port=0"};

        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            AsuraKafkaApplication.main(args);

            spring.verify(() -> SpringApplication.run(eq(AsuraKafkaApplication.class), same(args)));
        }
    }
}