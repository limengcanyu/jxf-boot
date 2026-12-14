package org.asura.webflux;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mockStatic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * 启动类。
 *
 * <p>{@code @ConfigurationPropertiesScan} 这一条单独断言：{@code @ConfigurationProperties} 的 record
 * 不加它就不会被注册成 Bean，症状是启动时报找不到 {@code WebfluxProperties}，
 * 而不是"配置没生效"。
 */
class AsuraWebfluxApplicationTest {

    @Test
    @DisplayName("同时带 @SpringBootApplication 与 @ConfigurationPropertiesScan")
    void isBootApplicationWithPropertiesScan() {
        assertThat(AsuraWebfluxApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
        assertThat(AsuraWebfluxApplication.class.getAnnotation(ConfigurationPropertiesScan.class)).isNotNull();
    }

    @Test
    @DisplayName("默认构造器可见且无副作用")
    void constructorHasNoSideEffects() {
        assertThat(new AsuraWebfluxApplication()).isNotNull();
    }

    @Test
    @DisplayName("main 把启动委托给 SpringApplication.run，主类与 args 原样传下去")
    void delegatesMainToSpringApplication() {
        String[] args = {"--spring.profiles.active=test"};

        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            AsuraWebfluxApplication.main(args);

            spring.verify(() -> SpringApplication.run(eq(AsuraWebfluxApplication.class), same(args)));
        }
    }

    @Test
    @DisplayName("main 不接返回值：接住上下文再丢弃只会让 IDE 报未使用变量")
    void ignoresRunResult() {
        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            spring.when(() -> SpringApplication.run(eq(AsuraWebfluxApplication.class), any(String[].class)))
                    .thenReturn(null);

            AsuraWebfluxApplication.main(new String[0]);

            spring.verify(() -> SpringApplication.run(eq(AsuraWebfluxApplication.class), any(String[].class)));
        }
    }
}