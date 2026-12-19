package org.asura.flaw;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mockStatic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.transaction.annotation.EnableTransactionManagement;

class AsuraFlawApplicationTest {

    @Test
    @DisplayName("带 @SpringBootApplication 与 @EnableTransactionManagement")
    void declaresAnnotations() {
        assertThat(AsuraFlawApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
        assertThat(AsuraFlawApplication.class.getAnnotation(EnableTransactionManagement.class)).isNotNull();
    }

    @Test
    @DisplayName("默认构造器可见且无副作用")
    void constructorHasNoSideEffects() {
        assertThat(new AsuraFlawApplication()).isNotNull();
    }

    @Test
    @DisplayName("main 委托给 SpringApplication.run")
    void delegatesMainToSpringApplication() {
        String[] args = {"--server.port=0"};

        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            AsuraFlawApplication.main(args);

            spring.verify(() -> SpringApplication.run(eq(AsuraFlawApplication.class), same(args)));
        }
    }
}