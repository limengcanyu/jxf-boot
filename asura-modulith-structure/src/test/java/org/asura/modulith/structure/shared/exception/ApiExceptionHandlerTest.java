package org.asura.modulith.structure.shared.exception;

import java.lang.reflect.Method;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 错误响应映射：每个业务异常对应一个固定状态和标题。
 *
 * <p>这里只断言"状态 + 标题"，不断言 detail 文案——detail 会带 id，改格式不该让测试红。
 * 订单不存在这条单独测，因为订单接口走的是真实 servlet 容器（IT），切片测试里够不到。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    private static Method oneParameterMethod() throws NoSuchMethodException {
        return String.class.getMethod("equals", Object.class);
    }

    private static ProblemDetail bodyOf(ResponseEntity<Object> response) {
        assertThat(response.getBody()).isInstanceOf(ProblemDetail.class);
        return (ProblemDetail) response.getBody();
    }

    @Test
    @DisplayName("订单不存在 → 404，标题“订单不存在”")
    void orderNotFound() {
        ProblemDetail problem = handler.handleOrderNotFound(new OrderNotFoundException(42L));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getTitle()).isEqualTo("订单不存在");
        assertThat(problem.getDetail()).contains("42");
    }

    @Test
    @DisplayName("用户不存在 → 404")
    void userNotFound() {
        ProblemDetail problem = handler.handleUserNotFound(new UserNotFoundException(7L));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getTitle()).isEqualTo("用户不存在");
    }

    @Test
    @DisplayName("重名 → 409")
    void duplicateUsername() {
        ProblemDetail problem = handler.handleDuplicateUsername(new DuplicateUsernameException("alice"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getTitle()).isEqualTo("用户名已存在");
    }

    @Test
    @DisplayName("商品不存在 → 404")
    void productNotFound() {
        ProblemDetail problem = handler.handleProductNotFound(new ProductNotFoundException(3L));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getTitle()).isEqualTo("商品不存在");
    }

    @Test
    @DisplayName("框架 404：资源不存在，路径补前导斜杠")
    void frameworkNotFound() {
        ResponseEntity<Object> response = handler.handleExceptionInternal(
                new NoResourceFoundException(HttpMethod.GET, "/api/nope", "api/nope"),
                null, new HttpHeaders(), HttpStatus.NOT_FOUND, null);

        ProblemDetail problem = bodyOf(response);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(problem.getTitle()).isEqualTo("资源不存在");
        assertThat(problem.getDetail()).isEqualTo("资源不存在：/api/nope");
    }

    @Test
    @DisplayName("框架 405：请求方法不支持，带上被拒的方法")
    void frameworkMethodNotAllowed() {
        ResponseEntity<Object> response = handler.handleExceptionInternal(
                new HttpRequestMethodNotSupportedException("DELETE"),
                null, new HttpHeaders(), HttpStatus.METHOD_NOT_ALLOWED, null);

        assertThat(bodyOf(response).getTitle()).isEqualTo("请求方法不支持");
        assertThat(bodyOf(response).getDetail()).isEqualTo("请求方法不支持：DELETE");
    }

    @Test
    @DisplayName("框架 415：Content-Type 不支持，带上收到的类型")
    void frameworkUnsupportedMediaType() {
        ResponseEntity<Object> response = handler.handleExceptionInternal(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON)),
                null, new HttpHeaders(), HttpStatus.UNSUPPORTED_MEDIA_TYPE, null);

        assertThat(bodyOf(response).getTitle()).isEqualTo("Content-Type 不支持");
        assertThat(bodyOf(response).getDetail()).startsWith("Content-Type 不支持：");
    }

    @Test
    @DisplayName("框架 406：响应体要写成 problem+json，否则协商失败写出空体")
    void frameworkNotAcceptableCarriesProblemJson() {
        ResponseEntity<Object> response = handler.handleExceptionInternal(
                new HttpMediaTypeNotAcceptableException(List.of(MediaType.TEXT_PLAIN)),
                null, new HttpHeaders(), HttpStatus.NOT_ACCEPTABLE, null);

        assertThat(bodyOf(response).getTitle()).isEqualTo("无法满足 Accept");
        assertThat(bodyOf(response).getDetail())
                .isEqualTo("Accept 无法满足：该路径只提供 application/json");
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    @DisplayName("参数类型不匹配：400「请求参数不合法」，详情带参数名与原值")
    void frameworkTypeMismatch() throws Exception {
        MethodArgumentTypeMismatchException mismatch = new MethodArgumentTypeMismatchException(
                "abc", Long.class, "id", new MethodParameter(oneParameterMethod(), 0), null);

        ResponseEntity<Object> response = handler.handleExceptionInternal(
                mismatch, null, new HttpHeaders(), HttpStatus.BAD_REQUEST, null);

        assertThat(bodyOf(response).getTitle()).isEqualTo("请求参数不合法");
        assertThat(bodyOf(response).getDetail()).isEqualTo("参数 id 的值 [abc] 类型不合法");
    }

    @Test
    @DisplayName("其它 4xx：一律「请求无法完成」，detail 只给状态码，不透出框架原文")
    void frameworkOtherClientError() {
        ResponseEntity<Object> response = handler.handleExceptionInternal(
                new IllegalStateException("internal detail"), null, new HttpHeaders(), HttpStatus.CONFLICT, null);

        assertThat(bodyOf(response).getTitle()).isEqualTo("请求无法完成");
        assertThat(bodyOf(response).getDetail()).isEqualTo("请求未能完成：HTTP 409");
        assertThat(bodyOf(response).getDetail()).doesNotContain("internal detail");
    }

    @Test
    @DisplayName("5xx 不伪装成 4xx：标题「服务端错误」")
    void frameworkServerError() {
        ResponseEntity<Object> response = handler.handleExceptionInternal(
                new IllegalStateException("boom"), null, new HttpHeaders(),
                HttpStatus.INTERNAL_SERVER_ERROR, null);

        assertThat(bodyOf(response).getTitle()).isEqualTo("服务端错误");
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    }

    @Test
    @DisplayName("400 但不是类型不匹配（例如请求头缺失）：仍「请求参数不合法」")
    void frameworkOtherBadRequest() {
        ResponseEntity<Object> response = handler.handleExceptionInternal(
                new IllegalStateException("missing header"), null, new HttpHeaders(),
                HttpStatus.BAD_REQUEST, null);

        assertThat(bodyOf(response).getTitle()).isEqualTo("请求参数不合法");
    }

    @Test
    @DisplayName("resourcePath 已带前导斜杠时不再重复加")
    void frameworkNotFoundWithSlashAlready() {
        ResponseEntity<Object> response = handler.handleExceptionInternal(
                new NoResourceFoundException(HttpMethod.GET, "/api/x", "/api/x"),
                null, new HttpHeaders(), HttpStatus.NOT_FOUND, null);

        assertThat(bodyOf(response).getDetail()).isEqualTo("资源不存在：/api/x");
    }
}
