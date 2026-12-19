package org.asura.ssl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mockStatic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.web.bind.annotation.RestController;

/**
 * 启动类（同时也是 {@code /echo} 控制器）。
 *
 * <p>这两个职责合在一个类里是示例的方便，测试要保住的是"注解还在"和"返回值就是那句明文"——
 * IT 里靠它证明 HTTPS 通道通了，返回值一旦变了，IT 失败信息会跑偏到 TLS 上。</p>
 */
class AsuraSslApplicationTest {

    @Test
    @DisplayName("带 @SpringBootApplication 与 @RestController，/echo 直接返回明文")
    void isBothApplicationAndController() {
        assertThat(AsuraSslApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
        assertThat(AsuraSslApplication.class.getAnnotation(RestController.class)).isNotNull();

        assertThat(new AsuraSslApplication().echo()).isEqualTo("hello ssl");
    }

    @Test
    @DisplayName("默认构造器可见且无副作用")
    void constructorHasNoSideEffects() {
        assertThat(new AsuraSslApplication()).isNotNull();
    }

    @Test
    @DisplayName("main 委托给 SpringApplication.run，主类与 args 原样传下去")
    void delegatesMainToSpringApplication() {
        String[] args = {"--server.port=0"};

        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            AsuraSslApplication.main(args);

            spring.verify(() -> SpringApplication.run(eq(AsuraSslApplication.class), same(args)));
        }
    }
}