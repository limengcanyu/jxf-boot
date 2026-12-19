package org.asura.completablefuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mockStatic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 启动类只做启动。
 */
class AsuraCompletablefutureApplicationTest {

    @Test
    @DisplayName("带 @SpringBootApplication")
    void declaresBootApplication() {
        assertThat(AsuraCompletablefutureApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
    }

    @Test
    @DisplayName("默认构造器可见且无副作用")
    void constructorHasNoSideEffects() {
        assertThat(new AsuraCompletablefutureApplication()).isNotNull();
    }

    @Test
    @DisplayName("main 委托给 SpringApplication.run，主类与 args 原样传下去")
    void delegatesMainToSpringApplication() {
        String[] args = {"--server.port=0"};

        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            AsuraCompletablefutureApplication.main(args);

            spring.verify(() -> SpringApplication.run(eq(AsuraCompletablefutureApplication.class), same(args)));
        }
    }
}