package org.asura.ai.alibaba;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mockStatic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

class AsuraAiAlibabaApplicationTest {

    @Test
    @DisplayName("带 @SpringBootApplication，且能直接实例化")
    void declaresAnnotation() {
        assertThat(AsuraAiAlibabaApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
        assertThat(new AsuraAiAlibabaApplication()).isNotNull();
    }

    @Test
    @DisplayName("main 委托给 SpringApplication.run")
    void delegatesMainToSpringApplication() {
        String[] args = {"--server.port=0"};

        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            AsuraAiAlibabaApplication.main(args);

            spring.verify(() -> SpringApplication.run(eq(AsuraAiAlibabaApplication.class), same(args)));
        }
    }
}