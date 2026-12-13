package org.asura.sse.web.exception;

import org.asura.sse.exception.ClientNotFoundException;
import org.asura.sse.exception.OrderNotFoundException;
import org.asura.sse.web.dto.SubscribeRequest;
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

    /** 只用于拿到带注解的 MethodParameter。 */
    static class Endpoint {

        @SuppressWarnings("unused")
        public void submit(SubscribeRequest request) {
        }
    }
}