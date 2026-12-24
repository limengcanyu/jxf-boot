package org.asura.graphql.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;

import graphql.execution.instrumentation.Instrumentation;

/**
 * 深度限制必须是"容器里真的有一个 Instrumentation Bean"。
 *
 * <p>只写一个 {@code @Component} 不注册成 Bean、或者写成普通对象，编译和启动都不会报错，
 * 查询也照常返回结果——限制根本没生效。这种"防护措施静默失效"只能靠断言 Bean 存在来拦。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class GraphQlQueryLimitConfigTest {

    @Autowired
    private ApplicationContext context;

    @Test
    @DisplayName("容器里注册了深度限制，且业务上限就是 MAX_QUERY_DEPTH")
    void registersDepthLimit() {
        // Boot 自己会注册 graphQlObservationInstrumentation（链路观测），所以按类型取单个会撞车：
        // 要断言的是"集合里有深度限制这一条"，而不是"只有这一条"
        assertThat(context.getBeansOfType(Instrumentation.class).values())
                .as("深度限制没注册成 Instrumentation Bean 时，限制根本不生效，查询照样跑")
                .hasAtLeastOneElementOfType(DepthLimitInstrumentation.class);
        assertThat(GraphQlQueryLimitConfig.MAX_QUERY_DEPTH).isEqualTo(8);
    }

    @Test
    @DisplayName("Bean 工厂方法必须真的返回实例：返回 null 时容器也能起，限制却彻底没了")
    void beanFactoryReturnsInstance() {
        DepthLimitInstrumentation instrumentation = (DepthLimitInstrumentation)
                new GraphQlQueryLimitConfig().maxQueryDepthInstrumentation();

        assertThat(instrumentation).isNotNull();
    }

    @Test
    @DisplayName("自省上限必须高于 GraphiQL 自省查询的实际深度 13")
    void introspectionLimitCoversGraphiql() {
        assertThat(GraphQlQueryLimitConfig.INTROSPECTION_MAX_QUERY_DEPTH)
                .as("上限一旦降到 13 以下，GraphiQL 打开就是空白 schema 面板")
                .isGreaterThan(13);
    }
}