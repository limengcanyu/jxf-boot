package org.asura.jwt;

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
 * <p>main 里传错主类（例如复制代码时忘改）不会编译报错，只会让 Spring 去扫一个不相干的包，
 * 所以这里把 {@code SpringApplication.run} 的入参断言死。
 */
class AsuraJwtApplicationTest {

    @Test
    @DisplayName("带 @SpringBootApplication")
    void isSpringBootApplication() {
        assertThat(AsuraJwtApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
    }

    @Test
    @DisplayName("默认构造器可见且无副作用")
    void constructorHasNoSideEffects() {
        assertThat(new AsuraJwtApplication()).isNotNull();
    }

    @Test
    @DisplayName("main 委托给 SpringApplication.run，主类与 args 原样传下去")
    void delegatesMainToSpringApplication() {
        String[] args = {"--server.port=0"};

        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            AsuraJwtApplication.main(args);

            spring.verify(() -> SpringApplication.run(eq(AsuraJwtApplication.class), same(args)));
        }
    }
}