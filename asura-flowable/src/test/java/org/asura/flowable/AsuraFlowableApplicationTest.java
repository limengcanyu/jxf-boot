package org.asura.flowable;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.AdditionalMatchers.aryEq;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mockStatic;

/**
 * 启动入口：把自身类与命令行参数交给 SpringApplication；上下文装配由 *IT 覆盖。
 */
class AsuraFlowableApplicationTest {

    @Test
    @DisplayName("main 委托 SpringApplication.run")
    void mainDelegates() {
        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            AsuraFlowableApplication.main(new String[]{"--server.port=0"});

            spring.verify(() -> SpringApplication.run(
                    eq(AsuraFlowableApplication.class), aryEq(new String[]{"--server.port=0"})));
        }
    }

    @Test
    @DisplayName("启动类带 @SpringBootApplication")
    void annotated() {
        assertThat(AsuraFlowableApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
    }
}
