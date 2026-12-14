package org.asura.guava;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mockStatic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.web.bind.annotation.RestController;

/**
 * 启动类只做启动：不带 Controller、不带 Runner，扫到的就是 org.asura.guava 这一个包。
 */
class AsuraGuavaApplicationTest {

    @Test
    @DisplayName("带 @SpringBootApplication，启动类上不挂 Web 注解")
    void isPureSpringBootApplication() {
        assertThat(AsuraGuavaApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
        assertThat(AsuraGuavaApplication.class.getAnnotation(RestController.class)).isNull();
    }

    @Test
    @DisplayName("默认构造器可见且无副作用")
    void constructorHasNoSideEffects() {
        assertThat(new AsuraGuavaApplication()).isNotNull();
    }

    @Test
    @DisplayName("main 委托给 SpringApplication.run，主类与 args 原样传下去")
    void delegatesMainToSpringApplication() {
        String[] args = {"--server.port=0"};

        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            AsuraGuavaApplication.main(args);

            spring.verify(() -> SpringApplication.run(eq(AsuraGuavaApplication.class), same(args)));
        }
    }
}