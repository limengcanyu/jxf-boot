package org.asura.arthas.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.lang.reflect.Method;
import java.util.List;

import org.asura.arthas.web.dto.QuoteRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * 统一错误体（RFC 9457）。
 *
 * <p>三段处理的区别值得留意：{@code IllegalArgumentException} 是可预期的领域校验，回 400 并带上原因；
 * 字段级校验失败回 400 但把错误**平铺成顶层属性**（前端能直接标红输入框）；
 * 其它异常回 500 且**只回"服务内部错误"**——堆栈进日志，不进响应。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    @DisplayName("领域校验失败 → 400，原因原样带回给调用方")
    void mapsIllegalArgumentToBadRequest() {
        ProblemDetail problem = handler.handleIllegalArgument(new IllegalArgumentException("数量必须大于 0，实际：0"));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getTitle()).isEqualTo("请求参数不合法");
        assertThat(problem.getDetail()).contains("数量必须大于 0");
    }

    @Test
    @DisplayName("未预期异常 → 500，且不把异常消息回给调用方")
    void hidesUnexpectedExceptionDetails() {
        ProblemDetail problem = handler.handleUnexpected(new IllegalStateException("数据库密码是 xxx"));

        assertThat(problem.getStatus()).isEqualTo(500);
        assertThat(problem.getTitle()).isEqualTo("服务端错误");
        assertThat(problem.getDetail()).isEqualTo("服务内部错误");
    }

    @Test
    @DisplayName("字段级校验失败：每个错误平铺成顶层属性，键就是字段名")
    void flattensFieldErrors() throws Exception {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new QuoteRequest(List.of()), "quoteRequest");
        binding.addError(new FieldError("quoteRequest", "lines", "lines 不能为空"));
        binding.addError(new FieldError("quoteRequest", "sku", "sku 不能为空"));
        MethodArgumentNotValidException exception = new MethodArgumentNotValidException(methodParameter(), binding);

        ResponseEntity<Object> response = handler.handleMethodArgumentNotValid(
                exception, new HttpHeaders(), HttpStatus.BAD_REQUEST, mock(WebRequest.class));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem).isNotNull();
        assertThat(problem.getTitle()).isEqualTo("参数校验失败");
        assertThat(problem.getProperties())
                .containsEntry("lines", "lines 不能为空")
                .containsEntry("sku", "sku 不能为空");
    }

    @Test
    @DisplayName("状态码沿用传进来的那个，不自己写死 400")
    void keepsGivenStatus() throws Exception {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new QuoteRequest(List.of()), "quoteRequest");
        MethodArgumentNotValidException exception = new MethodArgumentNotValidException(methodParameter(), binding);

        ResponseEntity<Object> response = handler.handleMethodArgumentNotValid(
                exception, new HttpHeaders(), HttpStatus.CONFLICT, mock(WebRequest.class));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    @DisplayName("领域异常没有 message 时，detail 回落成通用文案而不是 null")
    void illegalArgumentWithoutMessageFallsBack() {
        ProblemDetail problem = handler.handleIllegalArgument(new IllegalArgumentException());

        assertThat(problem.getDetail()).isEqualTo("请求参数不合法");
    }

    @Test
    @DisplayName("领域异常的 message 是空白串时同样回落，而不是回一串空格")
    void illegalArgumentWithBlankMessageFallsBack() {
        assertThat(handler.handleIllegalArgument(new IllegalArgumentException("   ")).getDetail())
                .isEqualTo("请求参数不合法");
    }

    @Test
    @DisplayName("框架 404：中文标题 + 路径补前导斜杠")
    void frameworkNotFoundIsChinese() {
        ResponseEntity<Object> response = handler.handleExceptionInternal(
                new NoResourceFoundException(HttpMethod.GET, "api/nope", "api/nope"),
                null, new HttpHeaders(), HttpStatus.NOT_FOUND, mock(WebRequest.class));

        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem).isNotNull();
        assertThat(problem.getTitle()).isEqualTo("资源不存在");
        assertThat(problem.getDetail()).isEqualTo("资源不存在：/api/nope");
    }

    @Test
    @DisplayName("框架 405 / 415 / 406 都译成中文，且不再出现异常原文")
    void otherFrameworkErrorsAreChinese() {
        ProblemDetail methodNotAllowed = body(handler.handleExceptionInternal(
                new HttpRequestMethodNotSupportedException("DELETE"),
                null, new HttpHeaders(), HttpStatus.METHOD_NOT_ALLOWED, mock(WebRequest.class)));
        assertThat(methodNotAllowed.getTitle()).isEqualTo("请求方法不支持");
        assertThat(methodNotAllowed.getDetail()).isEqualTo("请求方法不支持：DELETE");

        ProblemDetail unsupported = body(handler.handleExceptionInternal(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.<MediaType>of()),
                null, new HttpHeaders(), HttpStatus.UNSUPPORTED_MEDIA_TYPE, mock(WebRequest.class)));
        assertThat(unsupported.getTitle()).isEqualTo("Content-Type 不支持");
        assertThat(unsupported.getDetail()).contains("text/plain");

        ProblemDetail notAcceptable = body(handler.handleExceptionInternal(
                new HttpMediaTypeNotAcceptableException(List.of(MediaType.APPLICATION_JSON)),
                null, new HttpHeaders(), HttpStatus.NOT_ACCEPTABLE, mock(WebRequest.class)));
        assertThat(notAcceptable.getTitle()).isEqualTo("无法满足 Accept");
        assertThat(notAcceptable.getDetail()).contains("application/json");
    }

    @Test
    @DisplayName("400 走框架出口时也是中文，路径已带斜杠不再重复加")
    void frameworkBadRequestAndSlashAlready() {
        assertThat(body(handler.handleExceptionInternal(new IllegalStateException("x"),
                null, new HttpHeaders(), HttpStatus.BAD_REQUEST, mock(WebRequest.class))).getTitle())
                .isEqualTo("请求参数不合法");

        ProblemDetail notFound = body(handler.handleExceptionInternal(
                new NoResourceFoundException(HttpMethod.GET, "/api/x", "/api/x"),
                null, new HttpHeaders(), HttpStatus.NOT_FOUND, mock(WebRequest.class)));
        assertThat(notFound.getDetail()).isEqualTo("资源不存在：/api/x");
    }

    @Test
    @DisplayName("其它 4xx / 5xx 兜底也是中文")
    void otherStatusesFallBackToChinese() {
        assertThat(body(handler.handleExceptionInternal(new IllegalStateException("x"),
                null, new HttpHeaders(), HttpStatus.CONFLICT, mock(WebRequest.class))).getTitle())
                .isEqualTo("请求无法完成");
        assertThat(body(handler.handleExceptionInternal(new IllegalStateException("x"),
                null, new HttpHeaders(), HttpStatus.INTERNAL_SERVER_ERROR, mock(WebRequest.class))).getTitle())
                .isEqualTo("服务端错误");

        // detail 也要有内容：只断 title 时，detail 被换成空串也照样绿
        assertThat(body(handler.handleExceptionInternal(new IllegalStateException("x"),
                null, new HttpHeaders(), HttpStatus.CONFLICT, mock(WebRequest.class))).getDetail())
                .isEqualTo("请求未能完成：HTTP 409");
    }

    @Test
    @DisplayName("坏 JSON：中文文案，没有字段路径就不平铺属性")
    void unreadableBodyWithoutPath() {
        ProblemDetail problem = body(handler.handleHttpMessageNotReadable(
                new HttpMessageNotReadableException("Failed to read request", new IllegalStateException("boom"),
                        emptyInput()),
                new HttpHeaders(), HttpStatus.BAD_REQUEST, mock(WebRequest.class)));

        assertThat(problem.getTitle()).isEqualTo("请求体格式错误");
        assertThat(problem.getDetail()).isEqualTo("请求体无法解析，请检查 JSON 格式与字段类型");
        assertThat(problem.getProperties()).isNullOrEmpty();
    }

    @Test
    @DisplayName("浮点给了整数字段：报出 lines[0].unitPriceCents，而不是只说「请求体读不出来」")
    void unreadableBodyWithFieldPath() {
        JsonMapper strict = JsonMapper.builder()
                .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                .build();
        Throwable cause = org.assertj.core.api.Assertions.catchThrowable(() -> strict.readValue(
                "{\"lines\":[{\"sku\":\"A\",\"unitPriceCents\":19.99,\"quantity\":1}]}",
                QuoteRequest.class));
        assertThat(cause).isNotNull();

        ProblemDetail problem = body(handler.handleHttpMessageNotReadable(
                new HttpMessageNotReadableException("Failed to read request", cause, emptyInput()),
                new HttpHeaders(), HttpStatus.BAD_REQUEST, mock(WebRequest.class)));

        assertThat(problem.getProperties()).containsEntry("lines[0].unitPriceCents", "字段类型不合法");
    }

    private static ProblemDetail body(ResponseEntity<Object> response) {
        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem).isNotNull();
        return problem;
    }

    private static HttpInputMessage emptyInput() {
        return new HttpInputMessage() {
            @Override
            public java.io.InputStream getBody() {
                return java.io.InputStream.nullInputStream();
            }

            @Override
            public HttpHeaders getHeaders() {
                return new HttpHeaders();
            }
        };
    }

    private static MethodParameter methodParameter() throws NoSuchMethodException {
        Method method = OrderController.class.getMethod("quote", QuoteRequest.class);
        return new MethodParameter(method, 0);
    }
}