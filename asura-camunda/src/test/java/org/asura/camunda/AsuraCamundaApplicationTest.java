package org.asura.camunda;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mockStatic;

/**
 * 启动入口：只要能确认把自身类和命令行参数交给 SpringApplication 即可，
 * 真正的上下文装配由各 *IT 覆盖。
 */
class AsuraCamundaApplicationTest {

    @Test
    @DisplayName("main 把本类和原始参数转交 SpringApplication.run")
    void mainDelegatesToSpringApplication() {
        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            AsuraCamundaApplication.main(new String[]{"--server.port=0"});

            spring.verify(() -> SpringApplication.run(
                    org.mockito.ArgumentMatchers.eq(AsuraCamundaApplication.class),
                    org.mockito.AdditionalMatchers.aryEq(new String[]{"--server.port=0"})));
        }
    }

    @Test
    @DisplayName("启动类是 @SpringBootApplication")
    void annotatedAsSpringBootApplication() {
        assertThat(AsuraCamundaApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
        assertThat(Mockito.mockingDetails(AsuraCamundaApplication.class).isMock()).isFalse();
    }
}