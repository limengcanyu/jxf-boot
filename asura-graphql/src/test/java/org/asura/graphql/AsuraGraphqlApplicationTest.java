package org.asura.graphql;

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

/**
 * 启动类。
 *
 * <p>只测"会不会把启动委托出去"：真的 {@code SpringApplication.run} 一跑就是起 Web 服务、
 * 建 GraphQL schema，那是 {@code GraphQlApiIT} 的事。这里 mock 掉静态入口，
 * 钉的是"传进去的类是它自己、args 原样透传"——写错主类时的症状是上下文里没有 GraphQL 端点，
 * 而不是启动失败，很难一眼看出来。
 */
class AsuraGraphqlApplicationTest {

    @Test
    @DisplayName("类上必须有 @SpringBootApplication")
    void isBootApplication() {
        assertThat(AsuraGraphqlApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
    }

    @Test
    @DisplayName("默认构造器可见且无副作用：构造它不该顺手把服务起起来")
    void constructorHasNoSideEffects() {
        assertThat(new AsuraGraphqlApplication()).isNotNull();
    }

    @Test
    @DisplayName("main 把启动委托给 SpringApplication.run，主类与 args 原样传下去")
    void delegatesMainToSpringApplication() {
        String[] args = {"--spring.profiles.active=test", "--x=1"};

        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            AsuraGraphqlApplication.main(args);

            spring.verify(() -> SpringApplication.run(eq(AsuraGraphqlApplication.class), same(args)));
        }
    }

    @Test
    @DisplayName("main 返回值不接：接住上下文再丢弃只会让 IDE 报未使用变量")
    void ignoresRunResult() {
        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            spring.when(() -> SpringApplication.run(eq(AsuraGraphqlApplication.class), any(String[].class)))
                    .thenReturn(null);

            AsuraGraphqlApplication.main(new String[0]);

            spring.verify(() -> SpringApplication.run(eq(AsuraGraphqlApplication.class), any(String[].class)));
        }
    }
}