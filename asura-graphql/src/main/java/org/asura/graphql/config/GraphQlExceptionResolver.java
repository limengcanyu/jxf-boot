package org.asura.graphql.config;

import java.util.Map;

import org.asura.graphql.support.exception.GraphQlApiException;
import org.springframework.graphql.execution.DataFetcherExceptionResolverAdapter;
import org.springframework.graphql.execution.ErrorType;
import org.springframework.stereotype.Component;

import graphql.GraphQLError;
import graphql.schema.DataFetchingEnvironment;

/**
 * 把异常翻译成带 {@code code} 扩展的 GraphQL 错误。
 *
 * <p>做这件事而不是让异常原样冒泡，是因为 GraphQL 的错误响应默认 HTTP 200：
 * 客户端拿不到状态码，只能靠 {@code errors[].extensions.code} 判断"是参数错了还是数据没了"。
 *
 * <p>返回 {@code null} 表示"不是我能处理的异常"，交给下一个解析器（最后会变成 INTERNAL_ERROR）。
 */
@Component
public class GraphQlExceptionResolver extends DataFetcherExceptionResolverAdapter {

    @Override
    protected GraphQLError resolveToSingleError(Throwable exception, DataFetchingEnvironment environment) {
        if (exception instanceof GraphQlApiException apiException) {
            return error(apiException.code(), apiException.getMessage(), ErrorType.BAD_REQUEST);
        }
        if (exception instanceof IllegalArgumentException invalid) {
            return error("INVALID_INPUT", invalid.getMessage(), ErrorType.BAD_REQUEST);
        }
        return null;
    }

    private static GraphQLError error(String code, String message, ErrorType type) {
        return GraphQLError.newError()
                .message(message)
                .errorType(type)
                .extensions(Map.of("code", code))
                .build();
    }
}
