package org.asura.graphql.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.asura.graphql.exception.AuthorNotFoundException;
import org.asura.graphql.exception.BookNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.execution.ErrorType;

import graphql.GraphQLError;
import graphql.execution.ExecutionStepInfo;
import graphql.execution.ResultPath;
import graphql.language.Field;
import graphql.language.SourceLocation;
import graphql.schema.DataFetchingEnvironment;

/**
 * 异常 → GraphQL 错误 的翻译。
 *
 * <p>用子类把 {@code protected resolveToSingleError} 提成 public 来测。
 * {@code environment} 为 {@code null} 时主代码走"不带 path"的兜底分支，测 code/message 就够了；
 * 需要验证 path/行列号时才 mock 出 {@code getField()} 与 {@code getExecutionStepInfo().getPath()}
 * ——这两个正是 {@code GraphqlErrorBuilder.newError(environment)} 实际读的成员。
 */
class GraphQlExceptionResolverTest {

    private final ExposedResolver resolver = new ExposedResolver();

    @Test
    @DisplayName("业务异常：错误码进 extensions.code，消息原样保留，类型是 BAD_REQUEST")
    void translatesBusinessException() {
        GraphQLError error = resolver.translate(new BookNotFoundException("b404"));

        assertThat(error.getMessage()).isEqualTo("书籍不存在：b404");
        assertThat(error.getExtensions()).containsEntry("code", "BOOK_NOT_FOUND");
        assertThat(error.getErrorType()).isEqualTo(ErrorType.BAD_REQUEST);
    }

    @Test
    @DisplayName("两种业务异常的错误码不同：客户端靠 code 分支，不靠中文消息")
    void keepsCodesDistinct() {
        assertThat(resolver.translate(new AuthorNotFoundException("a9")).getExtensions())
                .containsEntry("code", "AUTHOR_NOT_FOUND");
        assertThat(resolver.translate(new BookNotFoundException("b9")).getExtensions())
                .containsEntry("code", "BOOK_NOT_FOUND");
    }

    @Test
    @DisplayName("IllegalArgumentException 归为 INVALID_INPUT：分页越界、空 input 都走这条路")
    void translatesIllegalArgument() {
        GraphQLError error = resolver.translate(new IllegalArgumentException("size 必须在 1..20 之间，收到 99"));

        assertThat(error.getMessage()).contains("size 必须在 1..20 之间");
        assertThat(error.getExtensions()).containsEntry("code", "INVALID_INPUT");
        assertThat(error.getErrorType()).isEqualTo(ErrorType.BAD_REQUEST);
    }

    @Test
    @DisplayName("认不出来的异常返回 null，交给下一个解析器")
    void ignoresUnknownExceptions() {
        assertThat(resolver.translate(new IllegalStateException("书籍 b9 的 authorId 不存在"))).isNull();
        assertThat(resolver.translate(new RuntimeException("随便"))).isNull();
    }

    @Test
    @DisplayName("extensions 里只有 code 一个键：不要把类名、堆栈塞给调用方")
    void doesNotLeakInternals() {
        GraphQLError error = resolver.translate(new IllegalStateException("内部细节"));

        assertThat(error).isNull();
        assertThat(resolver.translate(new BookNotFoundException("b1")).getExtensions())
                .containsOnlyKeys("code");
    }

    @Test
    @DisplayName("错误带 path 与行列号：客户端才能把错误挂回具体字段，而不是整条响应作废")
    void carriesPathAndLocation() {
        DataFetchingEnvironment environment = mock(DataFetchingEnvironment.class);
        when(environment.getField()).thenReturn(
                Field.newField("book").sourceLocation(new SourceLocation(1, 3)).build());
        ExecutionStepInfo stepInfo = mock(ExecutionStepInfo.class);
        when(stepInfo.getPath()).thenReturn(ResultPath.parse("/book"));
        when(environment.getExecutionStepInfo()).thenReturn(stepInfo);

        GraphQLError error = resolver.translate(new BookNotFoundException("b1"), environment);

        assertThat(error.getPath()).containsExactly("book");
        assertThat(error.getLocations()).containsExactly(new SourceLocation(1, 3));
        assertThat(error.getExtensions()).containsEntry("code", "BOOK_NOT_FOUND");
    }

    /** 只为了把 protected 方法露出来。 */
    private static final class ExposedResolver extends GraphQlExceptionResolver {

        GraphQLError translate(Throwable exception) {
            return resolveToSingleError(exception, (DataFetchingEnvironment) null);
        }

        GraphQLError translate(Throwable exception, DataFetchingEnvironment environment) {
            return resolveToSingleError(exception, environment);
        }
    }
}