package org.asura.knife4j;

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
 * 启动类。
 *
 * <p>{@code main} 里把主类写错（复制粘贴改了包名却忘改参数）不会编译失败，只会让 Spring 去扫一个
 * 不相干的包、然后以"找不到任何 Controller"的状态正常启动——所以把入参断言死。
 */
class AsuraKnife4jApplicationTest {

    @Test
    @DisplayName("带 @SpringBootApplication")
    void isSpringBootApplication() {
        assertThat(AsuraKnife4jApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
    }

    @Test
    @DisplayName("默认构造器可见且无副作用")
    void constructorHasNoSideEffects() {
        assertThat(new AsuraKnife4jApplication()).isNotNull();
    }

    @Test
    @DisplayName("main 委托给 SpringApplication.run，主类与 args 原样传下去")
    void delegatesMainToSpringApplication() {
        String[] args = {"--server.port=0"};

        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            AsuraKnife4jApplication.main(args);

            spring.verify(() -> SpringApplication.run(eq(AsuraKnife4jApplication.class), same(args)));
        }
    }
}