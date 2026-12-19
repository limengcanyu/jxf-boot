package org.asura.pulsar.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import org.asura.pulsar.exception.OrderEventRejectedException;
import org.asura.pulsar.exception.OrderNotFoundException;
import org.asura.pulsar.exception.OrderPublishException;
import org.asura.pulsar.web.dto.PlaceOrderRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;

/**
 * 错误体：用 RFC 9457 的 {@code ProblemDetail}，状态码本身就是契约。
 *
 * <p>最要紧的一条是发送失败返 503 而不是 500：503 表示"临时故障、请重试"，
 * 500 会让调用方以为自己的请求有问题，于是不去重试。另外 503 的 detail 必须是人话，
 * 不能把 broker 地址、内网 host 之类的内部信息漏出去。
 */
@DisplayName("ApiExceptionHandler：错误体与状态码")
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    @DisplayName("业务校验失败 → 400，detail 用异常消息")
    void rejectedBecomesBadRequest() {
        ProblemDetail detail = handler.onRejected(new OrderEventRejectedException("金额必须为正数"));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(detail.getTitle()).isEqualTo("订单事件不合法");
        assertThat(detail.getDetail()).isEqualTo("金额必须为正数");
    }

    @Test
    @DisplayName("参数校验失败 → 400，多个字段错误拼成一条可读文本")
    void invalidRequestJoinsFieldErrors() throws Exception {
        MethodArgumentNotValidException exception = validationException(
                new FieldError("req", "orderId", null, false, null, null, "不能为空"),
                new FieldError("req", "sequence", null, false, null, null, "最小不能小于1"));

        ProblemDetail detail = handler.onInvalidRequest(exception);

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(detail.getTitle()).isEqualTo("请求参数不合法");
        assertThat(detail.getDetail())
                .as("两个错误都要出现，且用分号分隔——只报第一个会让调用方来回试")
                .isEqualTo("orderId 不能为空; sequence 最小不能小于1");
    }

    @Test
    @DisplayName("参数校验失败但没有字段级错误时给默认文案")
    void invalidRequestFallsBackToDefaultMessage() throws Exception {
        ProblemDetail detail = handler.onInvalidRequest(validationException());

        assertThat(detail.getDetail()).isEqualTo("请求参数不合法");
    }

    @Test
    @DisplayName("订单不存在 → 404")
    void notFoundBecomesNotFound() {
        ProblemDetail detail = handler.onNotFound(new OrderNotFoundException("A1"));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(detail.getTitle()).isEqualTo("订单不存在");
        assertThat(detail.getDetail()).contains("A1");
    }

    @Test
    @DisplayName("发送失败 → 503，且不泄露 broker 地址")
    void publishFailureBecomesServiceUnavailable() {
        ProblemDetail detail = handler.onPublishFailure(
                new OrderPublishException("发布订单事件失败: orderId=A1, sequence=1", new RuntimeException("pulsar://10.0.0.7:6650")));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE.value());
        assertThat(detail.getTitle()).isEqualTo("发送失败");
        assertThat(detail.getDetail()).doesNotContain("10.0.0.7").contains("请稍后重试");
    }

    private static MethodArgumentNotValidException validationException(FieldError... errors) throws Exception {
        Method method = OrderController.class.getDeclaredMethod("place", PlaceOrderRequest.class);
        BeanPropertyBindingResult result =
                new BeanPropertyBindingResult(new Object(), "placeOrderRequest");
        for (FieldError error : errors) {
            result.addError(error);
        }
        return new MethodArgumentNotValidException(new MethodParameter(method, 0), result);
    }
}