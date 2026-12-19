package org.asura.redisson;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mockStatic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

class AsuraRedissonApplicationTest {

    @Test
    @DisplayName("带 @SpringBootApplication，且能直接实例化")
    void declaresAnnotation() {
        assertThat(AsuraRedissonApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
        assertThat(new AsuraRedissonApplication()).isNotNull();
    }

    @Test
    @DisplayName("main 委托给 SpringApplication.run")
    void delegatesMainToSpringApplication() {
        String[] args = {"--server.port=0"};

        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            AsuraRedissonApplication.main(args);

            spring.verify(() -> SpringApplication.run(eq(AsuraRedissonApplication.class), same(args)));
        }
    }
}