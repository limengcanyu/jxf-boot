package org.asura.sse.web.exception;

import org.asura.sse.exception.ClientNotFoundException;
import org.asura.sse.exception.OrderNotFoundException;
import org.asura.sse.web.dto.SubscribeRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 错误翻译表（RFC 9457）。
 * <p>
 * 这个类刻意没有 {@code Exception} 兜底，所以测试的重点是"框架 400 必须保持 400"：
 * 一旦有人手痒加个 {@code @ExceptionHandler(Exception.class)}，缺参数、坏 JSON 全会变成 500，
 * 客户端会以为服务端挂了而重试。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    @DisplayName("订单不存在 → 404，标题给中文")
    void orderNotFoundIsNotFound() {
        ProblemDetail problem = handler.handleOrderNotFound(new OrderNotFoundException("ORD-X"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getTitle()).isEqualTo("订单不存在");
        assertThat(problem.getDetail()).contains("ORD-X");
    }

    @Test
    @DisplayName("客户端不在线 → 404（语义是\"没人收\"，不是服务端错误）")
    void clientNotFoundIsNotFound() {
        ProblemDetail problem = handler.handleClientNotFound(new ClientNotFoundException("c1"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getTitle()).isEqualTo("客户端不在线");
        assertThat(problem.getDetail()).contains("c1");
    }

    @Test
    @DisplayName("字段校验失败 → 400，并逐项列出 field: message")
    void validationFailureKeepsBadRequest() throws Exception {
        BeanPropertyBindingResult bindingResult =
                new BeanPropertyBindingResult(new SubscribeRequest(null), "subscribeRequest");
        bindingResult.rejectValue("channel", "NotBlank", "频道不能为空");
        MethodArgumentNotValidException ex = new MethodArgumentNotValidException(
                new MethodParameter(Endpoint.class.getDeclaredMethod("submit", SubscribeRequest.class), 0),
                bindingResult);

        ResponseEntity<Object> response =
                handler.handleMethodArgumentNotValid(ex, HttpHeaders.EMPTY, HttpStatus.BAD_REQUEST, null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem).isNotNull();
        assertThat(problem.getTitle()).isEqualTo("参数校验失败");
        @SuppressWarnings("unchecked")
        List<String> errors = (List<String>) problem.getProperties().get("errors");
        assertThat(errors).containsExactly("channel: 频道不能为空");
    }

    @Test
    @DisplayName("JSON 解析失败（含枚举写错）→ 400，不被兜底成 500")
    void unreadableBodyKeepsBadRequest() {
        HttpMessageNotReadableException ex = new HttpMessageNotReadableException(
                "Cannot deserialize value of type `OrderStatus` from String \"SHIPPING\"",
                new MockHttpInputMessage(new byte[0]));

        ResponseEntity<Object> response =
                handler.handleHttpMessageNotReadable(ex, HttpHeaders.EMPTY, HttpStatus.BAD_REQUEST, null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem).isNotNull();
        assertThat(problem.getTitle()).isEqualTo("请求体格式错误");
        assertThat(problem.getDetail()).contains("枚举");
    }

    @Test
    @DisplayName("路径不存在 → 404 中文文案，detail 里带路径且只有一条前导斜杠")
    void noResourceFoundIsTranslated() {
        ResponseEntity<Object> response = handler.handleExceptionInternal(
                // Spring 7：第二参是给日志的 message，getResourcePath() 取的是第三参
                new NoResourceFoundException(HttpMethod.GET, "No static resource api/nope.", "api/nope"),
                null, HttpHeaders.EMPTY, HttpStatus.NOT_FOUND, null);

        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(problem).isNotNull();
        assertThat(problem.getTitle()).isEqualTo("资源不存在");
        assertThat(problem.getDetail()).isEqualTo("资源不存在：/api/nope");
    }

    @Test
    @DisplayName("路径为空时 detail 不拼出孤零零的冒号")
    void noResourceFoundWithoutPathStaysClean() {
        ResponseEntity<Object> response = handler.handleExceptionInternal(
                new NoResourceFoundException(HttpMethod.GET, "No static resource /", ""),
                null, HttpHeaders.EMPTY, HttpStatus.NOT_FOUND, null);

        assertThat(((ProblemDetail) response.getBody()).getDetail()).isEqualTo("资源不存在：");
    }

    @Test
    @DisplayName("框架给的路径已带前导斜杠时不再补一条")
    void noResourceFoundWithLeadingSlashStaysSingle() {
        ResponseEntity<Object> response = handler.handleExceptionInternal(
                new NoResourceFoundException(HttpMethod.GET, "No static resource", "/api/nope"),
                null, HttpHeaders.EMPTY, HttpStatus.NOT_FOUND, null);

        assertThat(((ProblemDetail) response.getBody()).getDetail()).isEqualTo("资源不存在：/api/nope");
    }

    @Test
    @DisplayName("方法不支持 → 405 中文文案，并告诉调用方该路径支持哪些方法")
    void methodNotSupportedIsTranslated() {
        HttpRequestMethodNotSupportedException ex =
                new HttpRequestMethodNotSupportedException("PUT", List.of("GET", "DELETE"));

        ResponseEntity<Object> response = handler.handleExceptionInternal(
                ex, null, HttpHeaders.EMPTY, HttpStatus.METHOD_NOT_ALLOWED, null);

        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem.getTitle()).isEqualTo("请求方法不支持");
        assertThat(problem.getDetail()).contains("PUT").contains("GET").contains("DELETE");
    }

    @Test
    @DisplayName("Content-Type 不支持 → 415 中文文案，并列出该接口只接受哪些类型")
    void mediaTypeNotSupportedIsTranslated() {
        HttpMediaTypeNotSupportedException ex = new HttpMediaTypeNotSupportedException(
                MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON));

        ResponseEntity<Object> response = handler.handleExceptionInternal(
                ex, null, HttpHeaders.EMPTY, HttpStatus.UNSUPPORTED_MEDIA_TYPE, null);

        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem.getTitle()).isEqualTo("请求内容类型不支持");
        assertThat(problem.getDetail()).contains("text/plain").contains("application/json");
    }

    @Test
    @DisplayName("Accept 不匹配 → 406 中文文案，并列出该接口只产出什么")
    void mediaTypeNotAcceptableIsTranslated() {
        HttpMediaTypeNotAcceptableException ex =
                new HttpMediaTypeNotAcceptableException(List.of(MediaType.TEXT_EVENT_STREAM));

        ResponseEntity<Object> response = handler.handleExceptionInternal(
                ex, null, HttpHeaders.EMPTY, HttpStatus.NOT_ACCEPTABLE, null);

        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem.getTitle()).isEqualTo("无法按 Accept 返回");
        assertThat(problem.getDetail()).contains("text/event-stream");
    }

    @Test
    @DisplayName("Last-Event-ID 不是数字 → 400 中文文案，点名参数与目标类型")
    void argumentTypeMismatchIsTranslated() {
        MethodArgumentTypeMismatchException ex = new MethodArgumentTypeMismatchException(
                "abc", Long.class, "Last-Event-ID", null, new IllegalArgumentException("bad"));

        ResponseEntity<Object> response = handler.handleExceptionInternal(
                ex, null, HttpHeaders.EMPTY, HttpStatus.BAD_REQUEST, null);

        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getTitle()).isEqualTo("参数类型错误");
        assertThat(problem.getDetail()).isEqualTo("参数 Last-Event-ID 的值无法解析为 Long：abc");
    }

    @Test
    @DisplayName("参数目标类型未知时也不抛 NPE，退回「合法值」")
    void argumentTypeMismatchWithoutRequiredType() {
        MethodArgumentTypeMismatchException ex = new MethodArgumentTypeMismatchException(
                "abc", null, "page", null, new IllegalArgumentException("bad"));

        ResponseEntity<Object> response = handler.handleExceptionInternal(
                ex, null, HttpHeaders.EMPTY, HttpStatus.BAD_REQUEST, null);

        assertThat(((ProblemDetail) response.getBody()).getDetail())
                .isEqualTo("参数 page 的值无法解析为 合法值：abc");
    }

    @Test
    @DisplayName("缺必填参数 → 400 中文文案，点名缺哪个参数")
    void missingParameterIsTranslated() {
        ResponseEntity<Object> response = handler.handleExceptionInternal(
                new MissingServletRequestParameterException("channel", "String"),
                null, HttpHeaders.EMPTY, HttpStatus.BAD_REQUEST, null);

        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem.getTitle()).isEqualTo("缺少请求参数");
        assertThat(problem.getDetail()).isEqualTo("缺少必要参数：channel");
    }

    @Test
    @DisplayName("没登记的框架异常也走中文兜底，绝不把异常消息原样回给客户端")
    void unknownFrameworkExceptionFallsBackToGenericChinese() {
        ResponseEntity<Object> response = handler.handleExceptionInternal(
                new IllegalStateException("jdbc:mysql://user:pass@host/db 连不上"),
                null, HttpHeaders.EMPTY, HttpStatus.BAD_REQUEST, null);

        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem.getTitle()).isEqualTo("请求不合法");
        assertThat(problem.getDetail()).isEqualTo("请求不合法，请检查路径、方法与请求头");
    }

    /** 只用于拿到带注解的 MethodParameter。 */
    static class Endpoint {

        @SuppressWarnings("unused")
        public void submit(SubscribeRequest request) {
        }
    }
}