package org.asura.tree.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.asura.tree.dto.ApiErrorResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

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
    @DisplayName("非 Jackson 来源的转换消息：400、错误码 bad-request，仍剥掉 at [Source: ...]")
    void stripsSourceLocationFromNonJacksonCause() {
        String raw = "Unexpected character '}' (code 125) at [Source: (String)\"{oops\"; line: 1, column: 6]";

        ResponseEntity<ApiErrorResponse> response = handle(new IllegalStateException(raw));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().error()).isEqualTo("bad-request");
        assertThat(response.getBody().message())
                .isEqualTo("Unexpected character '}' (code 125)")
                .doesNotContain("at [Source:").doesNotContain("line:");
    }

    @Test
    @DisplayName("Jackson 3（Boot 4 的报文转换）抛的坏 JSON：换成中文，不回 code 98 这种细节")
    void jackson3SyntaxErrorBecomesChinese() {
        Throwable failure = jackson3Failure();

        assertThat(handler.handleNotReadable(new HttpMessageNotReadableException("JSON parse error", failure, NO_BODY))
                .getBody().message())
                .isEqualTo("请求体不是合法的 JSON 或字段类型不匹配");
    }

    @Test
    @DisplayName("Jackson 2（jjwt 等仍在用）抛的坏 JSON：同样换中文")
    void jackson2SyntaxErrorBecomesChinese() {
        Throwable failure = jackson2Failure();

        assertThat(handler.handleNotReadable(new HttpMessageNotReadableException("JSON parse error", failure, NO_BODY))
                .getBody().message())
                .isEqualTo("请求体不是合法的 JSON 或字段类型不匹配");
    }

    @Test
    @DisplayName("路径不存在：404、错误码 not-found，带前导斜杠与否都归一")
    void notFoundCarriesPath() {
        ResponseEntity<ApiErrorResponse> absolute = handler.handleNotFound(
                new NoResourceFoundException(HttpMethod.GET, "No static resource api/nope", "/api/nope"));
        ResponseEntity<ApiErrorResponse> relative = handler.handleNotFound(
                new NoResourceFoundException(HttpMethod.GET, "No static resource api/nope", "api/nope"));
        ResponseEntity<ApiErrorResponse> blank = handler.handleNotFound(
                new NoResourceFoundException(HttpMethod.GET, "No static resource", ""));

        assertThat(absolute.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(absolute.getBody().error()).isEqualTo("not-found");
        assertThat(absolute.getBody().message()).isEqualTo("资源不存在：/api/nope");
        assertThat(relative.getBody().message()).isEqualTo("资源不存在：/api/nope");
        assertThat(blank.getBody().message()).isEqualTo("资源不存在：/");
    }

    @Test
    @DisplayName("resourcePath 为 null 时也不能拼出 \"资源不存在：null\"")
    void notFoundWithNullPath() {
        NoResourceFoundException broken = mock(NoResourceFoundException.class);
        when(broken.getResourcePath()).thenReturn(null);

        assertThat(handler.handleNotFound(broken).getBody().message()).isEqualTo("资源不存在：/");
    }

    @Test
    @DisplayName("方法不对：405，点名收到的方法并列出支持哪些")
    void methodNotSupportedNamesMethodAndSupported() {
        ResponseEntity<ApiErrorResponse> withList = handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("PUT", java.util.List.of("GET")));
        ResponseEntity<ApiErrorResponse> withoutList = handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("PUT"));

        assertThat(withList.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(withList.getBody().error()).isEqualTo("method-not-allowed");
        assertThat(withList.getBody().message()).contains("PUT").contains("[GET]");
        assertThat(withoutList.getBody().message()).contains("PUT").contains("未知");
    }

    @Test
    @DisplayName("框架没给出支持方法列表（null）时写「未知」，不要 NPE")
    void methodNotSupportedWithNullSupportedMethods() {
        HttpRequestMethodNotSupportedException broken = mock(HttpRequestMethodNotSupportedException.class);
        when(broken.getMethod()).thenReturn("PUT");
        when(broken.getSupportedHttpMethods()).thenReturn(null);

        assertThat(handler.handleMethodNotSupported(broken).getBody().message()).isEqualTo("请求方法不支持：PUT，该路径支持：未知");
    }

    @Test
    @DisplayName("支持方法列表为空集合时也写「未知」，不要回一个空的 []")
    void methodNotSupportedWithEmptySupportedMethods() {
        HttpRequestMethodNotSupportedException empty = mock(HttpRequestMethodNotSupportedException.class);
        when(empty.getMethod()).thenReturn("DELETE");
        when(empty.getSupportedHttpMethods()).thenReturn(java.util.Set.of());

        assertThat(handler.handleMethodNotSupported(empty).getBody().message()).isEqualTo("请求方法不支持：DELETE，该路径支持：未知");
    }

    @Test
    @DisplayName("Content-Type 不对：415，列出该路径接受哪些；拿不到列表时写未知")
    void mediaTypeNotSupportedListsAcceptedTypes() {
        ResponseEntity<ApiErrorResponse> withList = handler.handleMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, java.util.List.of(MediaType.APPLICATION_JSON)));
        ResponseEntity<ApiErrorResponse> withoutList = handler.handleMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException("不支持的媒体类型"));

        assertThat(withList.getStatusCode()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertThat(withList.getBody().error()).isEqualTo("unsupported-media-type");
        assertThat(withList.getBody().message()).contains("text/plain").contains("application/json");
        assertThat(withoutList.getBody().message()).contains("未知");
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

    /** 真让 Jackson 3 去解析坏 JSON，拿它抛出来的那个异常类（而不是手搓一个同名类） */
    private static Throwable jackson3Failure() {
        try {
            tools.jackson.databind.json.JsonMapper.builder().build().readTree("{bad");
        } catch (RuntimeException e) {
            return e;
        }
        throw new AssertionError("Jackson 3 应该拒绝这段坏 JSON");
    }

    /** 同上，走 Jackson 2：这条 classpath 上它还活着（jjwt 在用），不能假设只有 Jackson 3 */
    private static Throwable jackson2Failure() {
        try {
            new com.fasterxml.jackson.databind.ObjectMapper().readTree("{bad");
        } catch (Exception e) {
            return e;
        }
        throw new AssertionError("Jackson 2 应该拒绝这段坏 JSON");
    }

    private ResponseEntity<ApiErrorResponse> handle(Throwable cause) {
        return handler.handleNotReadable(
                new HttpMessageNotReadableException("JSON parse error", cause, NO_BODY));
    }

    @Test
    @DisplayName("406 带 JSON body：返回 ApiErrorResponse 会再协商一次，结果还是空响应")
    void notAcceptableCarriesBody() {
        var exception = new HttpMediaTypeNotAcceptableException(List.of(MediaType.APPLICATION_XML));

        ResponseEntity<byte[]> response = handler.handleNotAcceptable(exception);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_ACCEPTABLE);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(new String(response.getBody(), StandardCharsets.UTF_8))
                .contains("\"error\":\"not-acceptable\"")
                .contains("Accept");
    }

    @Test
    @DisplayName("404/405/415 的错误体都带 Content-Type：否则 Accept 不兼容时只剩 Content-Length: 0")
    void everyResponseDeclaresJson() {
        assertThat(handler.handleNotFound(new NoResourceFoundException(HttpMethod.GET, "/api/nope", "api/nope"))
                .getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException(HttpMethod.DELETE.name()))
                .getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(handler.handleMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException("text/plain"))
                .getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
    }
}
