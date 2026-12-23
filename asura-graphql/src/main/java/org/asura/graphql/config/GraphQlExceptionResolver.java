package org.asura.graphql.config;

import java.util.Map;

import org.asura.graphql.exception.GraphQlApiException;
import org.springframework.graphql.execution.DataFetcherExceptionResolverAdapter;
import org.springframework.graphql.execution.ErrorType;
import org.springframework.stereotype.Component;

import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.schema.DataFetchingEnvironment;

/**
 * 把异常翻译成带 {@code code} 扩展的 GraphQL 错误。
 *
 * <p>做这件事而不是让异常原样冒泡，是因为 GraphQL 的错误响应默认 HTTP 200：
 * 客户端拿不到状态码，只能靠 {@code errors[].extensions.code} 判断"是参数错了还是数据没了"。
 *
 * <p>错误里还必须带 <b>path</b>，这一点比 code 更容易漏：业务错误看起来"格式完整"，但没有 path
 * 的 error 挂不回具体字段。Apollo 的 {@code errorPolicy: "all"} 靠 path 把错误合并进 {@code data}，
 * 没有 path 时整条响应只能丢弃——一个页面上并行查了 5 个字段、只有 1 个失败，用户看到的是整页空白，
 * 而不是那一个模块的错误提示。
 *
 * <p>所以这里用 {@link GraphqlErrorBuilder#newError(DataFetchingEnvironment)} 而不是
 * {@code GraphQLError.newError()}：前者会从环境里取出字段的源码位置和 {@code ResultPath}，
 * 后者只给一个空 {@code locations: []}，实测客户端拿到的 {@code errors[0]} 里既没有 path 也没有行号。
 *
 * <p>返回 {@code null} 表示"不是我能处理的异常"，交给下一个解析器（最后会变成 INTERNAL_ERROR）。
 */
@Component
public class GraphQlExceptionResolver extends DataFetcherExceptionResolverAdapter {

    @Override
    protected GraphQLError resolveToSingleError(Throwable exception, DataFetchingEnvironment environment) {
        if (exception instanceof GraphQlApiException apiException) {
            return error(apiException.code(), apiException.getMessage(), ErrorType.BAD_REQUEST, environment);
        }
        if (exception instanceof IllegalArgumentException invalid) {
            return error("INVALID_INPUT", invalid.getMessage(), ErrorType.BAD_REQUEST, environment);
        }
        return null;
    }

    /**
     * {@code environment} 为 {@code null} 只是单测里为了不 mock 整条执行上下文留的口子；
     * 生产路径上 {@code DataFetcherExceptionResolverAdapter} 一定传非空环境。
     */
    private static GraphQLError error(String code, String message, ErrorType type,
                                      DataFetchingEnvironment environment) {
        GraphqlErrorBuilder<?> builder = environment == null
                ? GraphqlErrorBuilder.newError()
                : GraphqlErrorBuilder.newError(environment);
        return builder
                .message(message)
                .errorType(type)
                .extensions(Map.of("code", code))
                .build();
    }
}