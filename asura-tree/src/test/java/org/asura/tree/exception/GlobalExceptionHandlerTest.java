package org.asura.tree.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.InputStream;
import org.asura.tree.dto.ApiErrorResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;

/**
 * 请求体读不出来时的文案。
 *
 * <p>这类处理器的价值全在"错误消息能被前端原样显示"上，所以每条用例断言的是文案本身，
 * 而不是"有没有抛异常"——Jackson 的原始消息里带包名、字节偏移和内部开关名，直接回给用户等于泄漏实现。
 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    private static final HttpInputMessage NO_BODY = new HttpInputMessage() {
        @Override
        public InputStream getBody() {
            return InputStream.nullInputStream();
        }

        @Override
        public HttpHeaders getHeaders() {
            return new HttpHeaders();
        }
    };

    @Test
    @DisplayName("坏 JSON：状态 400、错误码 bad-request，消息里剥掉 at [Source: ...]")
    void stripsJacksonSourceLocation() {
        String raw = "Unexpected character '}' (code 125) at [Source: (String)\"{oops\"; line: 1, column: 6]";

        ResponseEntity<ApiErrorResponse> response = handle(new IllegalStateException(raw));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().error()).isEqualTo("bad-request");
        assertThat(response.getBody().message())
                .isEqualTo("Unexpected character '}' (code 125)")
                .doesNotContain("at [Source:").doesNotContain("line:");
    }

    @Test
    @DisplayName("空 body 有专门文案，不复述 Spring 的方法签名")
    void missingBodyHasDedicatedMessage() {
        String raw = "Required request body is missing: public java.util.List<org.asura.tree.domain.TreeNode> "
                + "org.asura.tree.controller.TreeController.query(org.asura.tree.domain.TreeCriteria)";

        ResponseEntity<ApiErrorResponse> response = handle(new IllegalStateException(raw));

        assertThat(response.getBody().message()).isEqualTo("请求体不能为空");
    }

    @Test
    @DisplayName("Jackson 包了两层描述时只留根因")
    void unwrapsWrappedError() {
        String raw = "JSON parse error: Cannot construct instance (error: 期望的是对象，但收到的是字符串)";

        ResponseEntity<ApiErrorResponse> response = handle(new IllegalStateException(raw));

        assertThat(response.getBody().message()).isEqualTo("期望的是对象，但收到的是字符串");
    }

    @Test
    @DisplayName("消息去掉位置信息后什么都不剩时给一句兜底文案，不回空串")
    void emptyAfterCleaningFallsBack() {
        String raw = " at [Source: (String)\"null\"; line: 1, column: 1]";

        ResponseEntity<ApiErrorResponse> response = handle(new IllegalStateException(raw));

        assertThat(response.getBody().message()).isEqualTo("报文格式不合法");
    }

    @Test
    @DisplayName("根因消息为 null 或空白时给通用文案")
    void blankCauseMessageFallsBack() {
        assertThat(handle(new IllegalStateException("   ")).getBody().message())
                .isEqualTo("请求体不能为空或格式不合法");
        assertThat(handle(new IllegalStateException((String) null)).getBody().message())
                .isEqualTo("请求体不能为空或格式不合法");
    }

    @Test
    @DisplayName("连根因都取不到时也不能 NPE")
    void nullMostSpecificCauseFallsBack() {
        // getMostSpecificCause() 正常不会返回 null，这里是为防御性分支留一条可执行路径
        HttpMessageNotReadableException broken = mock(HttpMessageNotReadableException.class);
        when(broken.getMostSpecificCause()).thenReturn(null);

        assertThat(handler.handleNotReadable(broken).getBody().message())
                .isEqualTo("请求体不能为空或格式不合法");
    }

    private ResponseEntity<ApiErrorResponse> handle(Throwable cause) {
        return handler.handleNotReadable(
                new HttpMessageNotReadableException("JSON parse error", cause, NO_BODY));
    }
}