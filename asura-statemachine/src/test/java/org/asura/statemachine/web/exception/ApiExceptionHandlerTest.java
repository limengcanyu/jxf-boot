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
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.web.bind.MethodArgumentNotValidException;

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
    @DisplayName("订单不存在 → 404；订单号重复 → 409；未知事件 → 400")
    void orderExceptionMapsStatus() {
        assertThat(handler.handleOrderException(new OrderNotFoundException("o-1")).getStatus())
                .isEqualTo(404);
        assertThat(handler.handleOrderException(new DuplicateOrderNoException("NO-1")).getStatus())
                .isEqualTo(409);
        assertThat(handler.handleOrderException(new UnknownEventException("TELEPORT")).getStatus())
                .isEqualTo(400);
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

    /** 只为构造 MethodParameter。 */
    static class ValidationEndpoint {
        @SuppressWarnings("unused")
        public void submit(TransitionRequest request) {
        }
    }
}