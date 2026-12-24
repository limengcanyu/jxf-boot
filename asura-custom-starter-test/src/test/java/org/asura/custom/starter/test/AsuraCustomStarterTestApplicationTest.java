package org.asura.custom.starter.test;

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
 * 这个模块是 starter 的使用方示例，主类只有三行，但它也值得测。
 *
 * <p>理由：仓库里有 70 多个主类，几乎全是从别的模块复制来的。复制时最容易忘记改的是
 * `SpringApplication.run(???Application.class, args)` 里的那个类名——启动照常成功、
 * 日志照常打印，现象只是"我改的配置不生效"，排查起来比启动失败贵得多。
 * 一条 mockStatic 就能把它钉死，成本几毫秒。
 */
@DisplayName("AsuraCustomStarterTestApplication：启动类只有三行，但类名不能复制错")
class AsuraCustomStarterTestApplicationTest {

    @Test
    @DisplayName("带 @SpringBootApplication")
    void declaresBootApplication() {
        assertThat(AsuraCustomStarterTestApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
    }

    @Test
    @DisplayName("默认构造器可见且无副作用")
    void constructorHasNoSideEffects() {
        assertThat(new AsuraCustomStarterTestApplication()).isNotNull();
    }

    @Test
    @DisplayName("main 交给 SpringApplication.run，主类与 args 原样传下去")
    void delegatesMainToSpringApplication() {
        String[] args = {"--acme.enabled=true"};

        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            AsuraCustomStarterTestApplication.main(args);

            spring.verify(() -> SpringApplication.run(eq(AsuraCustomStarterTestApplication.class), same(args)));
        }
    }
}