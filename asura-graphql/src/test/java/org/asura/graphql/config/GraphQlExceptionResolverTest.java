package org.asura.graphql.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.asura.graphql.exception.AuthorNotFoundException;
import org.asura.graphql.exception.BookNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.execution.ErrorType;

import graphql.GraphQLError;
import graphql.schema.DataFetchingEnvironment;

/**
 * 异常 → GraphQL 错误 的翻译。
 *
 * <p>用子类把 {@code protected resolveToSingleError} 提成 public 来测：走公开的
 * {@code resolveException(环境, 异常)} 需要造 {@link DataFetchingEnvironment}，
 * 而这个方法的实现压根不读它——为不读的参数造 mock，把测试绑在了 Spring GraphQL 的内部分发逻辑上。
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

    /** 只为了把 protected 方法露出来。 */
    private static final class ExposedResolver extends GraphQlExceptionResolver {

        GraphQLError translate(Throwable exception) {
            return resolveToSingleError(exception, (DataFetchingEnvironment) null);
        }
    }
}