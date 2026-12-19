package org.asura.graphql.exception;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 业务异常的错误码契约。
 *
 * <p>错误码会出现在 {@code errors[0].extensions.code}，客户端按它分支；
 * 消息只给人看、可以随时改。所以这里断言的组合是"码稳定 + 消息里带 id"，
 * 而不是整段中文相等——否则改一个标点就得改测试。
 */
class GraphQlApiExceptionTest {

    @Test
    @DisplayName("code 与 message 分离：改文案不影响客户端分支")
    void keepsCodeSeparateFromMessage() {
        BookNotFoundException exception = new BookNotFoundException("b1");

        assertThat(exception.code()).isEqualTo("BOOK_NOT_FOUND");
        assertThat(exception.getMessage()).contains("b1");
    }

    @Test
    @DisplayName("两种子类各有稳定错误码，且都带 id 便于排查")
    void subclassesCarryOwnCodes() {
        assertThat(new AuthorNotFoundException("a1"))
                .isInstanceOf(GraphQlApiException.class)
                .satisfies(exception -> {
                    assertThat(exception.code()).isEqualTo("AUTHOR_NOT_FOUND");
                    assertThat(exception.getMessage()).contains("a1");
                });
    }

    @Test
    @DisplayName("是 RuntimeException：DataFetcher 里抛不用声明，解析器才接得住")
    void isUnchecked() {
        assertThat(new BookNotFoundException("b1")).isInstanceOf(RuntimeException.class);
    }
}