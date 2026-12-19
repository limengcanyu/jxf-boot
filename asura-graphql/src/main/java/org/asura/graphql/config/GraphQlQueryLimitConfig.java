package org.asura.graphql.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import graphql.execution.instrumentation.Instrumentation;

/**
 * 查询深度上限。
 *
 * <p>这个 schema 是自引用的：{@code Author.books → Book.author → Author.books ...}，正常用法里嵌套
 * 两三层就够，但没有任何机制阻止客户端写到几百层。GraphQL 的解析是逐层递归的，一次深查询就能把栈打穿、
 * 把 CPU 吃满，而且请求体只有几百字节——比 REST 的 {@code size=100000} 更隐蔽。
 *
 * <p>{@link DepthLimitInstrumentation} 在执行前静态检查查询文档的深度，超限直接中止，
 * 不会进入任何 DataFetcher，所以后端一次查询都不会发出去。Spring Boot 的 GraphQL 自动配置会收集
 * 容器里所有 {@link Instrumentation} Bean 装到 {@code GraphQlSource} 上，注册这一个 Bean 就够了。
 *
 * <p>上限取 8：正常页面里 {@code authors { books { author { name } } }} 的深度是 4，
 * 留一倍余量，同时把 12 层的递归挡在门外。自省查询（GraphiQL 打开时发的 IntrospectionQuery）另算一档，
 * 原因见 {@link DepthLimitInstrumentation} 的类注释。
 */
@Configuration(proxyBeanMethods = false)
public class GraphQlQueryLimitConfig {

    /** 单次业务查询允许的最大嵌套深度。 */
    public static final int MAX_QUERY_DEPTH = 8;

    /** 自省查询允许的最大嵌套深度：GraphiQL 标准 IntrospectionQuery 实测深度 13，留余量给更新版本的客户端。 */
    public static final int INTROSPECTION_MAX_QUERY_DEPTH = 20;

    @Bean
    Instrumentation maxQueryDepthInstrumentation() {
        return new DepthLimitInstrumentation(MAX_QUERY_DEPTH, INTROSPECTION_MAX_QUERY_DEPTH);
    }
}