package org.asura.cosid;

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
 * 启动类的三条硬约束：注解在、构造器无副作用、main 只做一件事（委托给 SpringApplication.run）。
 *
 * <p>不启 Spring 上下文：这个模块的启动要连库（jdbc store 会 initSchema），
 * 单测不该为此起容器；"能不能启动成功"由 {@code IdEndpointsIT} 证明。
 */
class AsuraCosidApplicationTest {

    @Test
    @DisplayName("带 @SpringBootApplication")
    void declaresBootApplication() {
        assertThat(AsuraCosidApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
    }

    @Test
    @DisplayName("默认构造器可见且无副作用")
    void constructorHasNoSideEffects() {
        assertThat(new AsuraCosidApplication()).isNotNull();
    }

    @Test
    @DisplayName("main 委托给 SpringApplication.run，主类与 args 原样传下去")
    void delegatesMainToSpringApplication() {
        String[] args = {"--server.port=0"};

        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            AsuraCosidApplication.main(args);

            spring.verify(() -> SpringApplication.run(eq(AsuraCosidApplication.class), same(args)));
        }
    }
}