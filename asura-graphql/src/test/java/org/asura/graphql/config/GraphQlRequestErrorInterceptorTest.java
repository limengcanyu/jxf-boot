package org.asura.graphql.config;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.ResponseError;
import org.springframework.graphql.execution.ErrorType;
import org.springframework.graphql.server.WebGraphQlInterceptor;
import org.springframework.graphql.server.WebGraphQlRequest;
import org.springframework.graphql.server.WebGraphQlResponse;
import org.springframework.graphql.support.DefaultExecutionGraphQlResponse;

import graphql.ErrorClassification;
import graphql.ExecutionInput;
import graphql.ExecutionResult;
import graphql.ExecutionResultImpl;
import graphql.GraphQLError;
import graphql.language.SourceLocation;
import reactor.core.publisher.Mono;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 解析/校验阶段错误的补码。
 *
 * <p>主体测 {@code needsCode} / {@code rebuild} 两个静态入口；另外用真实的
 * {@link WebGraphQlResponse}（由 {@code ExecutionResult} 拼出来）覆盖 {@code intercept} 的
 * "零错误返回原实例""已有码返回原实例"两条短路，这两条不测就只能靠 IT 间接管。
 */
class GraphQlRequestErrorInterceptorTest {

    @Test
    @DisplayName("未知字段：补 GRAPHQL_VALIDATION_FAILED，行列号保留，不塞空 path")
    void codesValidationError() {
        ResponseError error = error("Field 'bookx' in type 'Query' is undefined",
                graphql.ErrorType.ValidationError, List.of(new SourceLocation(1, 3)), List.of());

        GraphQLError coded = GraphQlRequestErrorInterceptor.rebuild(List.of(error)).get(0);

        assertThat(coded.getExtensions()).containsEntry("code", "GRAPHQL_VALIDATION_FAILED");
        assertThat(coded.getErrorType()).isEqualTo(graphql.ErrorType.ValidationError);
        assertThat(coded.getMessage()).contains("bookx");
        assertThat(coded.getLocations()).containsExactly(new SourceLocation(1, 3));
        // 空列表不能传进 builder：会被序列化成 "path": []，客户端以为错误挂在根上
        assertThat(coded.getPath()).isNullOrEmpty();
    }

    @Test
    @DisplayName("语法错：码是 GRAPHQL_PARSE_FAILED，与校验错分开，客户端才知道是文档写坏了还是字段写错了")
    void codesParseError() {
        ResponseError error = error("Invalid syntax with offending token '<EOF>'",
                graphql.ErrorType.InvalidSyntax, List.of(new SourceLocation(1, 11)), List.of());

        assertThat(GraphQlRequestErrorInterceptor.rebuild(List.of(error)).get(0).getExtensions())
                .containsEntry("code", "GRAPHQL_PARSE_FAILED");
    }

    @Test
    @DisplayName("已带码的错误不覆盖原码，但 path 要原样带过去")
    void keepsExistingCodeAndPath() {
        ResponseError business = error("书籍不存在：b1", ErrorType.BAD_REQUEST,
                List.of(new SourceLocation(1, 3)), List.of("book"), Map.of("code", "BOOK_NOT_FOUND"));

        assertThat(GraphQlRequestErrorInterceptor.needsCode(List.of(business))).isFalse();

        GraphQLError rebuilt = GraphQlRequestErrorInterceptor.rebuild(List.of(business)).get(0);
        assertThat(rebuilt.getExtensions()).containsEntry("code", "BOOK_NOT_FOUND");
        assertThat(rebuilt.getPath()).containsExactly("book");
    }

    @Test
    @DisplayName("一条缺码就整体重建：builder.errors 只收完整列表，不能只替换其中一条")
    void rebuildsWholeListWhenAnyErrorLacksCode() {
        ResponseError business = error("书籍不存在：b1", ErrorType.BAD_REQUEST,
                List.of(new SourceLocation(1, 3)), List.of("book"), Map.of("code", "BOOK_NOT_FOUND"));
        ResponseError validation = error("Missing field argument 'id'", graphql.ErrorType.ValidationError,
                List.of(new SourceLocation(1, 3)), List.of());

        assertThat(GraphQlRequestErrorInterceptor.needsCode(List.of(business, validation))).isTrue();

        List<GraphQLError> rebuilt = GraphQlRequestErrorInterceptor.rebuild(List.of(business, validation));
        assertThat(rebuilt).hasSize(2);
        assertThat(rebuilt.get(0).getExtensions()).containsEntry("code", "BOOK_NOT_FOUND");
        assertThat(rebuilt.get(1).getExtensions()).containsEntry("code", "GRAPHQL_VALIDATION_FAILED");
    }

    @Test
    @DisplayName("extensions 为 null 时按缺码处理，不能 NPE")
    void treatsNullExtensionsAsMissing() {
        ResponseError error = mock(ResponseError.class);
        when(error.getExtensions()).thenReturn(null);

        assertThat(GraphQlRequestErrorInterceptor.needsCode(List.of(error))).isTrue();
    }

    @Test
    @DisplayName("locations 为空时不设置，避免输出空数组")
    void skipsEmptyLocations() {
        ResponseError error = error("Validation error", graphql.ErrorType.ValidationError, List.of(), List.of());

        assertThat(GraphQlRequestErrorInterceptor.rebuild(List.of(error)).get(0).getLocations()).isEmpty();
    }

    @Test
    @DisplayName("intercept：缺码时补码进响应，零错误与已带码的响应原样返回（同一个实例，不重建）")
    void interceptsOnlyWhenCodeMissing() {
        WebGraphQlInterceptor interceptor = new GraphQlRequestErrorInterceptor();

        WebGraphQlResponse validation = response(GraphQLError.newError()
                .message("Validation error (FieldUndefined@[bookx])")
                .errorType(graphql.ErrorType.ValidationError)
                .location(new SourceLocation(1, 3))
                .build());
        WebGraphQlResponse coded = interceptor.intercept(request(), chainReturning(validation)).block();
        assertThat(coded).isNotNull();
        assertThat(coded.getErrors()).hasSize(1);
        assertThat(coded.getErrors().get(0).getExtensions()).containsEntry("code", "GRAPHQL_VALIDATION_FAILED");

        WebGraphQlResponse clean = response();
        assertThat(interceptor.intercept(request(), chainReturning(clean)).block()).isSameAs(clean);

        WebGraphQlResponse business = response(GraphQLError.newError()
                .message("书籍不存在：b1")
                .errorType(ErrorType.BAD_REQUEST)
                .extensions(Map.of("code", "BOOK_NOT_FOUND"))
                .build());
        assertThat(interceptor.intercept(request(), chainReturning(business)).block()).isSameAs(business);
    }

    @Test
    @DisplayName("extensions / path / locations 全为 null：不 NPE，只补 code")
    void handlesAllNullFields() {
        ResponseError error = mock(ResponseError.class);
        when(error.getMessage()).thenReturn("boom");
        when(error.getErrorType()).thenReturn(ErrorType.BAD_REQUEST);
        when(error.getExtensions()).thenReturn(null);
        when(error.getParsedPath()).thenReturn(null);
        when(error.getLocations()).thenReturn(null);

        GraphQLError coded = GraphQlRequestErrorInterceptor.rebuild(List.of(error)).get(0);

        assertThat(coded.getExtensions()).containsEntry("code", "GRAPHQL_VALIDATION_FAILED");
    }

    private static WebGraphQlRequest request() {
        return mock(WebGraphQlRequest.class);
    }

    private static WebGraphQlInterceptor.Chain chainReturning(WebGraphQlResponse response) {
        WebGraphQlInterceptor.Chain chain = mock(WebGraphQlInterceptor.Chain.class);
        when(chain.next(any(WebGraphQlRequest.class))).thenReturn(Mono.just(response));
        return chain;
    }

    private static WebGraphQlResponse response(GraphQLError... errors) {
        ExecutionResult result = new ExecutionResultImpl(List.<GraphQLError>of(errors));
        ExecutionInput input = ExecutionInput.newExecutionInput("{ bookx { id } }").build();
        return new WebGraphQlResponse(new DefaultExecutionGraphQlResponse(input, result));
    }

    private static ResponseError error(String message, ErrorClassification type,
                                       List<SourceLocation> locations, List<Object> path) {
        return error(message, type, locations, path, Map.of());
    }

    /** 业务错误的 extensions 里带 code；校验/语法错的 extensions 是空 map。 */
    private static ResponseError error(String message, ErrorClassification type, List<SourceLocation> locations,
                                       List<Object> path, Map<String, Object> extensions) {
        ResponseError error = mock(ResponseError.class);
        when(error.getMessage()).thenReturn(message);
        when(error.getErrorType()).thenReturn(type);
        when(error.getLocations()).thenReturn(locations);
        when(error.getParsedPath()).thenReturn(path);
        when(error.getExtensions()).thenReturn(extensions);
        return error;
    }
}