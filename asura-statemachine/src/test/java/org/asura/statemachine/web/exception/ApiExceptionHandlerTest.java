package org.asura.statemachine.web.exception;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.List;
import org.asura.statemachine.domain.OrderEvent;
import org.asura.statemachine.domain.OrderStatus;
import org.asura.statemachine.exception.DuplicateOrderNoException;
import org.asura.statemachine.exception.IllegalTransitionException;
import org.asura.statemachine.exception.OrderNotFoundException;
import org.asura.statemachine.exception.StaleOrderStatusException;
import org.asura.statemachine.exception.UnknownEventException;
import org.asura.statemachine.web.dto.TransitionRequest;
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
import org.springframework.web.servlet.resource.NoResourceFoundException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * 业务异常 → problem+json 的映射。
 *
 * <p>这层没有 {@code Exception.class} 兜底，是刻意保留的形态：一把梭会把 404/405/415 全变 500。
 * 这里验证的是"每条业务异常都映射到它自己的状态码与结构化字段"。</p>
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    @DisplayName("非法流转：409 + 当前状态 + 被拒事件 + 可执行事件（前端据此重绘按钮）")
    void illegalTransition() {
        ProblemDetail problem = handler.handleIllegalTransition(new IllegalTransitionException(
                OrderStatus.CREATED, OrderEvent.SHIP, List.of(OrderEvent.PAY, OrderEvent.CANCEL)));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getTitle()).isEqualTo("状态流转不被允许");
        assertThat(problem.getProperties())
                .containsEntry("currentStatus", "CREATED")
                .containsEntry("rejectedEvent", "SHIP")
                .containsEntry("allowedEvents", List.of("PAY", "CANCEL"));
    }

    @Test
    @DisplayName("订单不存在 → 404；订单号重复 → 409；未知事件 → 400，标题各说各的事")
    void orderExceptionMapsStatus() {
        ProblemDetail notFound = handler.handleOrderException(new OrderNotFoundException("o-1"));
        ProblemDetail duplicate = handler.handleOrderException(new DuplicateOrderNoException("NO-1"));
        ProblemDetail unknown = handler.handleOrderException(new UnknownEventException("TELEPORT"));

        assertThat(notFound.getStatus()).isEqualTo(404);
        assertThat(notFound.getTitle()).isEqualTo("订单不存在");
        assertThat(duplicate.getStatus()).isEqualTo(409);
        assertThat(duplicate.getTitle()).isEqualTo("订单号已存在");
        assertThat(unknown.getStatus()).isEqualTo(400);
        assertThat(unknown.getTitle()).isEqualTo("未知事件");
    }

    @Test
    @DisplayName("并发推进 → 409，标题不是笼统的「业务处理失败」")
    void staleStatusHasItsOwnTitle() {
        ProblemDetail problem = handler.handleOrderException(
                new StaleOrderStatusException("o-1", OrderStatus.CREATED, OrderStatus.PAID));

        assertThat(problem.getTitle()).isEqualTo("状态已被并发修改");
    }

    @Test
    @DisplayName("状态被并发推进 → 409，带上期望与实际状态（调用方据此重读最新状态）")
    void staleStatusMapsConflict() {
        ProblemDetail problem = handler.handleOrderException(
                new StaleOrderStatusException("o-1", OrderStatus.CREATED, OrderStatus.PAID));

        assertThat(problem.getStatus()).isEqualTo(409);
        assertThat(problem.getDetail()).contains("CREATED").contains("PAID");
    }

    @Test
    @DisplayName("字段校验失败 → 400，errors 是 field → message 的映射（同字段只留第一条）")
    void validationErrorsAsMap() throws Exception {
        Method method = ValidationEndpoint.class.getDeclaredMethod("submit", TransitionRequest.class);
        BeanPropertyBindingResult bindingResult =
                new BeanPropertyBindingResult(new TransitionRequest(null), "request");
        bindingResult.rejectValue("event", "NotBlank", "event 不能为空");
        var exception = new MethodArgumentNotValidException(new MethodParameter(method, 0), bindingResult);

        ResponseEntity<Object> response = handler.handleMethodArgumentNotValid(
                exception, HttpHeaders.EMPTY, HttpStatus.BAD_REQUEST, null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem.getTitle()).isEqualTo("参数校验失败");
        assertThat(problem.getProperties())
                .containsEntry("errors", java.util.Map.of("event", "event 不能为空"));
    }

    @Test
    @DisplayName("坏 JSON → 400，不把解析细节回给调用方")
    void unreadableBody() {
        HttpMessageNotReadableException exception = new HttpMessageNotReadableException(
                "JSON parse error", new MockHttpInputMessage(new byte[0]));

        ResponseEntity<Object> response = handler.handleHttpMessageNotReadable(
                exception, HttpHeaders.EMPTY, HttpStatus.BAD_REQUEST, null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(((ProblemDetail) response.getBody()).getTitle()).isEqualTo("请求体格式错误");
    }

    @Test
    @DisplayName("404 路径不存在 → 中文标题，detail 更像「接口不存在：/api/nope」而不是 No static resource")
    void noResourceFoundIsChinese() throws Exception {
        ResponseEntity<Object> response = handler.handleExceptionInternal(
                new NoResourceFoundException(HttpMethod.GET, "GET /api/nope", "api/nope"),
                null, HttpHeaders.EMPTY, HttpStatus.NOT_FOUND, null);

        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem.getTitle()).isEqualTo("接口不存在");
        assertThat(problem.getDetail()).isEqualTo("接口不存在：/api/nope");
    }

    @Test
    @DisplayName("405 → 中文标题 + 列出可用方法；后端没给允许集合时写「无」，不留空")
    void methodNotSupportedIsChinese() throws Exception {
        ProblemDetail withMethods = (ProblemDetail) handler.handleExceptionInternal(
                new HttpRequestMethodNotSupportedException("PUT", List.of("GET", "POST")),
                null, HttpHeaders.EMPTY, HttpStatus.METHOD_NOT_ALLOWED, null).getBody();
        ProblemDetail withoutMethods = (ProblemDetail) handler.handleExceptionInternal(
                new HttpRequestMethodNotSupportedException("DELETE", (List<String>) null),
                null, HttpHeaders.EMPTY, HttpStatus.METHOD_NOT_ALLOWED, null).getBody();

        assertThat(withMethods.getTitle()).isEqualTo("请求方法不支持");
        assertThat(withMethods.getDetail()).isEqualTo("该接口不支持 PUT 方法，可用方法：GET、POST");
        assertThat(withoutMethods.getDetail()).isEqualTo("该接口不支持 DELETE 方法，可用方法：无");
    }

    @Test
    @DisplayName("415 列可用 Content-Type；406 列可用 Accept，并强制 problem+json（否则响应体是空的）")
    void mediaTypeErrorsAreChinese() throws Exception {
        ProblemDetail unsupported = (ProblemDetail) handler.handleExceptionInternal(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON)),
                null, HttpHeaders.EMPTY, HttpStatus.UNSUPPORTED_MEDIA_TYPE, null).getBody();

        ResponseEntity<Object> notAcceptableResponse = handler.handleExceptionInternal(
                new HttpMediaTypeNotAcceptableException(List.of(MediaType.APPLICATION_JSON)),
                null, HttpHeaders.EMPTY, HttpStatus.NOT_ACCEPTABLE, null);

        assertThat(unsupported.getTitle()).isEqualTo("不支持的请求类型");
        assertThat(unsupported.getDetail()).contains("text/plain").contains("application/json");
        assertThat(((ProblemDetail) notAcceptableResponse.getBody()).getDetail())
                .startsWith("无法按 Accept 头返回");
        assertThat(notAcceptableResponse.getHeaders().getContentType())
                .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    @DisplayName("未覆盖的其它状态 → 4xx 与 5xx 各自一句兜底，5xx 不暴露原始异常文本")
    void otherStatusesFallBack() throws Exception {
        ProblemDetail client = (ProblemDetail) handler.handleExceptionInternal(
                new IllegalStateException("内部细节不应外泄"),
                null, HttpHeaders.EMPTY, HttpStatus.BAD_REQUEST, null).getBody();
        ProblemDetail server = (ProblemDetail) handler.handleExceptionInternal(
                new IllegalStateException("内部细节不应外泄"),
                null, HttpHeaders.EMPTY, HttpStatus.INTERNAL_SERVER_ERROR, null).getBody();

        assertThat(client.getTitle()).isEqualTo("请求不合法");
        assertThat(client.getDetail()).isEqualTo("请求无法处理，请检查请求参数");
        assertThat(client.getDetail()).doesNotContain("内部细节");
        assertThat(server.getTitle()).isEqualTo("服务内部错误");
        assertThat(server.getDetail()).isEqualTo("服务处理请求时发生内部错误");
        assertThat(server.getDetail()).doesNotContain("内部细节");
    }

    @Test
    @DisplayName("传进来的响应头原样带出去：丢掉 Allow / Retry-After，客户端就不知道还能怎么重试")
    void forwardsGivenHeaders() {
        HttpHeaders given = new HttpHeaders();
        given.set("Retry-After", "5");

        ResponseEntity<Object> response = handler.handleExceptionInternal(
                new IllegalStateException("x"), null, given, HttpStatus.TOO_MANY_REQUESTS, null);

        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("5");
    }

    @Test
    @DisplayName("字段拼错 → 400，detail 点名未知字段，另给 field 键供前端标红")
    void unknownFieldIsNamed() throws Exception {
        JsonMapper strict = JsonMapper.builder()
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();
        Throwable jackson = org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class,
                () -> strict.readValue("{\"event\":\"PAY\",\"eventX\":\"typo\"}", TransitionRequest.class));

        var exception = new HttpMessageNotReadableException("JSON", jackson, new MockHttpInputMessage(new byte[0]));
        ProblemDetail problem = (ProblemDetail) handler.handleHttpMessageNotReadable(
                exception, HttpHeaders.EMPTY, HttpStatus.BAD_REQUEST, null).getBody();

        assertThat(problem.getTitle()).isEqualTo("请求体格式错误");
        assertThat(problem.getDetail()).isEqualTo("请求体包含未知字段：eventX，请检查字段拼写");
        assertThat(problem.getProperties()).containsEntry("field", "eventX");
    }

    @Test
    @DisplayName("未知字段识别对空 cause、同名但无 getPropertyName 的异常都要安全返回 null")
    void unrecognizedFieldDetectionIsDefensive() {
        assertThat(ApiExceptionHandler.unrecognizedFieldOf(null)).isNull();
        assertThat(ApiExceptionHandler.unrecognizedFieldOf(new IllegalStateException("x"))).isNull();
        assertThat(ApiExceptionHandler.unrecognizedFieldOf(new UnrecognizedPropertyException("fake"))).isNull();
    }

    /** 与 Jackson 的异常同名但没有 getPropertyName：反射分支失败时不能把 400 变成 500。 */
    static class UnrecognizedPropertyException extends RuntimeException {
        UnrecognizedPropertyException(String message) {
            super(message);
        }
    }

    /** 只为构造 MethodParameter。 */
    static class ValidationEndpoint {
        @SuppressWarnings("unused")
        public void submit(TransitionRequest request) {
        }
    }
}