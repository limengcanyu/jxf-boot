package org.asura.graphql.config;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.graphql.ResponseError;
import org.springframework.graphql.server.WebGraphQlInterceptor;
import org.springframework.graphql.server.WebGraphQlRequest;
import org.springframework.graphql.server.WebGraphQlResponse;
import org.springframework.stereotype.Component;

import graphql.ErrorType;
import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.language.SourceLocation;
import reactor.core.publisher.Mono;

/**
 * 给"请求还没进执行引擎就失败"的错误补上 {@code extensions.code}。
 *
 * <p>{@link GraphQlExceptionResolver} 只能管 DataFetcher 里抛出来的异常。写错字段名、漏传必填参数、
 * 参数类型不对、文档语法错——这四类错误在 <b>解析/校验阶段</b> 就已经失败，根本不会进 DataFetcher，
 * 于是它们的响应里只有 graphql-java 骨架给的 {@code extensions.classification: ValidationError}，
 * 没有本模块对外承诺的 {@code code}。
 *
 * <p>这在实际使用里是最常触发的一条路径：前端把 {@code bookId} 写成 {@code bookID}、把 {@code size}
 * 当成字符串传，拿到的错误码是 {@code undefined}。客户端按 {@code code} 分支的写法要么崩在
 * {@code switch} 的默认分支里，要么只能退回匹配英文报错文本——而这正是引入 code 想避免的事。
 *
 * <p>补的码沿用 Apollo / GraphQL over HTTP 生态的既定名字，客户端不必为本模块另写一套判断：
 * <ul>
 *   <li>{@code GRAPHQL_PARSE_FAILED} —— 文档语法错（graphql-java 的 {@code InvalidSyntax}）</li>
 *   <li>{@code GRAPHQL_VALIDATION_FAILED} —— schema 校验错（未知字段、缺参数、类型不符）</li>
 * </ul>
 *
 * <p>只补缺的，不覆盖已有的：业务错误、{@code QUERY_TOO_DEEP} 都自带 code，重建时必须原样保留。
 */
@Component
public class GraphQlRequestErrorInterceptor implements WebGraphQlInterceptor {

    /** 与 {@link GraphQlExceptionResolver} 里的 {@code extensions.code} 同一个键。 */
    public static final String CODE = "code";

    /** 文档语法错。 */
    public static final String GRAPHQL_PARSE_FAILED = "GRAPHQL_PARSE_FAILED";

    /** schema 校验错：未知字段、缺必填参数、参数类型不符。 */
    public static final String GRAPHQL_VALIDATION_FAILED = "GRAPHQL_VALIDATION_FAILED";

    @Override
    public Mono<WebGraphQlResponse> intercept(WebGraphQlRequest request, Chain chain) {
        return chain.next(request).map(response -> {
            List<ResponseError> errors = response.getErrors();
            // 正常响应（零错误）与已全部带码的响应走原路返回，不做多余重建
            if (errors.isEmpty() || !needsCode(errors)) {
                return response;
            }
            return response.transform(builder -> builder.errors(rebuild(errors)));
        });
    }

    /** 只要有一条缺 code 就整体重建：{@code builder.errors(...)} 只接受完整列表，不能只换一条。 */
    static boolean needsCode(List<ResponseError> errors) {
        return errors.stream().anyMatch(error -> {
            Map<String, Object> extensions = error.getExtensions();
            return extensions == null || !extensions.containsKey(CODE);
        });
    }

    static List<GraphQLError> rebuild(List<ResponseError> errors) {
        return errors.stream().map(GraphQlRequestErrorInterceptor::rebuild).toList();
    }

    private static GraphQLError rebuild(ResponseError error) {
        Map<String, Object> extensions = new LinkedHashMap<>();
        if (error.getExtensions() != null) {
            extensions.putAll(error.getExtensions());
        }
        extensions.putIfAbsent(CODE, inferredCode(error));

        GraphqlErrorBuilder<?> builder = GraphqlErrorBuilder.newError()
                .message(error.getMessage())
                .errorType(error.getErrorType())
                .extensions(extensions);
        // 空 path / 空 locations 不能设：graphql-java 会照实序列化成 "path": []、"locations": []，
        // 客户端见到空数组会以为是"挂在根上"，而实际含义是"不知道挂在哪儿"
        List<Object> path = error.getParsedPath();
        if (path != null && !path.isEmpty()) {
            builder.path(path);
        }
        List<SourceLocation> locations = error.getLocations();
        if (locations != null && !locations.isEmpty()) {
            builder.locations(locations);
        }
        return builder.build();
    }

    static String inferredCode(ResponseError error) {
        return error.getErrorType() == ErrorType.InvalidSyntax
                ? GRAPHQL_PARSE_FAILED
                : GRAPHQL_VALIDATION_FAILED;
    }
}