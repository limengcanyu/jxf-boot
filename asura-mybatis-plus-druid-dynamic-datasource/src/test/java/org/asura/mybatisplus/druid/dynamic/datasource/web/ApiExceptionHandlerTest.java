package org.asura.mybatisplus.druid.dynamic.datasource.web;

import org.asura.mybatisplus.druid.dynamic.datasource.exception.UserNotFoundException;
import org.asura.mybatisplus.druid.dynamic.datasource.tenant.exception.InvalidTenantException;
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
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 异常处理器只接“预期内”的异常：状态码和 errors 结构都在这层定。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    private final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/tenants");

    /** 只为构造 MethodParameter。 */
    @SuppressWarnings("unused")
    private void accepts(String value) {
    }

    @SuppressWarnings("unused")
    private void acceptsLong(Long value) {
    }

    private MethodArgumentNotValidException validationException(String field, String message) throws Exception {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "request");
        binding.addError(new FieldError("request", field, message));
        MethodParameter parameter = new MethodParameter(
                ApiExceptionHandlerTest.class.getDeclaredMethod("accepts", String.class), 0);
        return new MethodArgumentNotValidException(parameter, binding);
    }

    @Test
    @DisplayName("路径参数类型不对回 400 统一信封，而不是 Boot 默认错误页")
    void mapsTypeMismatch() throws Exception {
        MethodParameter parameter = new MethodParameter(
                ApiExceptionHandlerTest.class.getDeclaredMethod("acceptsLong", Long.class), 0);
        MethodArgumentTypeMismatchException e = new MethodArgumentTypeMismatchException(
                "abc", Long.class, "id", parameter, new NumberFormatException("For input string: \"abc\""));

        ProblemDetail detail = handler.handleTypeMismatch(e, request).getBody();

        assertThat(detail.getStatus()).isEqualTo(400);
        assertThat(detail.getTitle()).isEqualTo("请求有误");
        assertThat(detail.getDetail()).isEqualTo("参数 id 的值 abc 无法转换为 Long");
        assertThat(detail.getProperties()).containsEntry("field", "id");
    }

    @Test
    @DisplayName("拿不到目标类型时 detail 里写「期望类型」，不能出现 null")
    void mapsTypeMismatchWithoutRequiredType() {
        MethodArgumentTypeMismatchException e = new MethodArgumentTypeMismatchException(
                "abc", null, "id", null, null);

        ProblemDetail detail = handler.handleTypeMismatch(e, request).getBody();

        assertThat(detail.getStatus()).isEqualTo(400);
        assertThat(detail.getDetail()).doesNotContain("null").contains("期望类型");
    }

    @Test
    @DisplayName("没给 Content-Type 时 415 的 detail 写「未知类型」而不是 null")
    void mapsMediaTypeNotSupportedWithoutContentType() {
        HttpMediaTypeNotSupportedException e = new HttpMediaTypeNotSupportedException(
                (MediaType) null, List.of(MediaType.APPLICATION_JSON));

        ProblemDetail detail = handler.handleMediaTypeNotSupported(e, request).getBody();

        assertThat(detail.getStatus()).isEqualTo(415);
        assertThat(detail.getDetail()).contains("未知类型");
        // supported 是给客户端程序读的：detail 里是拼好的句子，机器判断只能靠这个数组
        assertThat(detail.getProperties()).containsEntry("supported", List.of("application/json"));
    }

    @Test
    @DisplayName("业务异常转成对应状态码的 problem detail")
    void mapsApiExceptionToProblemDetail() {
        ProblemDetail detail = handler.handleApiException(new UserNotFoundException(7L), request).getBody();

        assertThat(detail.getStatus()).isEqualTo(404);
        assertThat(detail.getTitle()).isEqualTo("资源不存在");
        assertThat(detail.getDetail()).isEqualTo("用户不存在：7");
        assertThat(detail.getInstance()).hasToString("/api/tenants");
    }

    @Test
    @DisplayName("400 类异常同样保留自己的提示")
    void mapsBadRequestException() {
        ProblemDetail detail = handler.handleApiException(new InvalidTenantException("key 不合法"), request).getBody();

        assertThat(detail.getStatus()).isEqualTo(400);
        assertThat(detail.getDetail()).isEqualTo("key 不合法");
    }

    @Test
    @DisplayName("字段错误没有默认提示时兜底成“非法值”，不能输出 null")
    void fallsBackWhenMessageMissing() throws Exception {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "request");
        binding.addError(new FieldError("request", "displayName", null, false, null, null, null));
        MethodParameter parameter = new MethodParameter(
                ApiExceptionHandlerTest.class.getDeclaredMethod("accepts", String.class), 0);

        ProblemDetail detail = handler.handleValidation(
                new MethodArgumentNotValidException(parameter, binding), request).getBody();

        assertThat(detail.getProperties().get("errors").toString()).contains("displayName").contains("非法值");
    }

    @Test
    @DisplayName("字段校验失败：errors 里带字段名与提示")
    void exposesFieldErrors() throws Exception {
        ProblemDetail detail = handler.handleValidation(validationException("username", "用户名不能为空"), request)
                .getBody();

        assertThat(detail.getStatus()).isEqualTo(400);
        assertThat(detail.getTitle()).isEqualTo("请求有误");
        assertThat(detail.getProperties()).containsKey("errors");
        assertThat(detail.getProperties().get("errors").toString())
                .contains("username").contains("用户名不能为空");
    }

    @Test
    @DisplayName("响应头写死 problem+json：错误体不跟 Accept 走，xml 客户端也拿得到 body")
    void responseAlwaysProblemJson() {
        ResponseEntity<ProblemDetail> response = handler.handleApiException(new UserNotFoundException(7L), request);

        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("未知路径 → 404，detail 里带方法和路径")
    void mapsNoResourceFound() {
        ProblemDetail detail = handler.handleNoResource(
                new NoResourceFoundException(HttpMethod.GET, "/nope", "/nope"), request).getBody();

        assertThat(detail.getStatus()).isEqualTo(404);
        assertThat(detail.getTitle()).isEqualTo("资源不存在");
        assertThat(detail.getDetail()).contains("GET").contains("/api/tenants");
    }

    @Test
    @DisplayName("关掉静态资源映射后的 NoHandlerFound 走同一条：404")
    void mapsNoHandlerFound() {
        ProblemDetail detail = handler.handleNoHandler(
                new NoHandlerFoundException("GET", "/nope", new HttpHeaders()), request).getBody();

        assertThat(detail.getStatus()).isEqualTo(404);
        assertThat(detail.getDetail()).contains("/nope");
    }

    @Test
    @DisplayName("方法写错 → 405，并把支持的方法列出来")
    void mapsMethodNotSupported() {
        ProblemDetail detail = handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("PUT", List.of("GET", "POST")), request).getBody();

        assertThat(detail.getStatus()).isEqualTo(405);
        assertThat(detail.getDetail()).contains("GET/POST").contains("PUT");
        assertThat(detail.getProperties().get("supported").toString()).contains("GET").contains("POST");
    }

    @Test
    @DisplayName("服务端也不知道支持什么方法时，detail 只说“不支持 X”，不能拼出空列表")
    void mapsMethodNotSupportedWithoutSupportedList() {
        ProblemDetail detail = handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("PATCH", (java.util.List<String>) null), request).getBody();

        assertThat(detail.getStatus()).isEqualTo(405);
        assertThat(detail.getDetail()).isEqualTo("该接口不支持 PATCH 方法");
        assertThat(detail.getProperties().get("supported").toString()).isEqualTo("[]");
    }

    @Test
    @DisplayName("Content-Type 不对 → 415，说清只收什么")
    void mapsMediaTypeNotSupported() {
        ProblemDetail detail = handler.handleMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON)),
                request).getBody();

        assertThat(detail.getStatus()).isEqualTo(415);
        assertThat(detail.getDetail()).contains("application/json").contains("text/plain");
    }

    @Test
    @DisplayName("Accept 满足不了 → 406，要把能产出什么告诉客户端")
    void mapsNotAcceptable() {
        ProblemDetail detail = handler.handleNotAcceptable(
                new HttpMediaTypeNotAcceptableException(List.of(MediaType.APPLICATION_JSON)), request).getBody();

        assertThat(detail.getStatus()).isEqualTo(406);
        assertThat(detail.getDetail()).contains("application/json");
        assertThat(detail.getProperties().get("producible").toString()).contains("application/json");
    }

    @Test
    @DisplayName("坏 JSON → 400，detail 不含 Jackson 的英文原文")
    void mapsUnreadableBody() {
        ProblemDetail detail = handler.handleUnreadableBody(new HttpMessageNotReadableException(
                "Unrecognized token 'key'", new MockHttpInputMessage("{\"key\":".getBytes(StandardCharsets.UTF_8))),
                request).getBody();

        assertThat(detail.getStatus()).isEqualTo(400);
        assertThat(detail.getDetail()).contains("JSON").doesNotContain("Unrecognized");
    }

    @Test
    @DisplayName("不认识的状态码不硬翻成“请求失败”，退回标准 reason phrase")
    void fallsBackToReasonPhrase() {
        assertThat(Problems.titleOf(HttpStatus.I_AM_A_TEAPOT)).isEqualTo("I'm a teapot");
        assertThat(Problems.titleOf(HttpStatus.CONFLICT)).isEqualTo("资源已存在");
    }
}
