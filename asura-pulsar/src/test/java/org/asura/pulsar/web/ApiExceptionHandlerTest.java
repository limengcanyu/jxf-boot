package org.asura.pulsar.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import org.asura.pulsar.exception.OrderEventRejectedException;
import org.asura.pulsar.exception.OrderNotFoundException;
import org.asura.pulsar.exception.OrderPublishException;
import org.asura.pulsar.web.dto.PlaceOrderRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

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

    @Test
    @DisplayName("路径不存在 → 404，前导斜杠有无、空白、null 都归一成 /xxx")
    void unknownPathNormalizesPath() {
        ProblemDetail absolute = handler.onUnknownPath(
                new NoResourceFoundException(HttpMethod.GET, "No static resource api/nope", "/api/nope"));
        ProblemDetail relative = handler.onUnknownPath(
                new NoResourceFoundException(HttpMethod.GET, "No static resource api/nope", "api/nope"));
        ProblemDetail blank = handler.onUnknownPath(
                new NoResourceFoundException(HttpMethod.GET, "No static resource", ""));

        NoResourceFoundException nullPath = mock(NoResourceFoundException.class);
        when(nullPath.getResourcePath()).thenReturn(null);

        assertThat(absolute.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(absolute.getTitle()).isEqualTo("资源不存在");
        // 不能无条件补斜杠：getResourcePath() 已带斜杠时再拼一个就成了 //api/nope
        assertThat(absolute.getDetail()).isEqualTo("资源不存在：/api/nope");
        assertThat(relative.getDetail()).isEqualTo("资源不存在：/api/nope");
        assertThat(blank.getDetail()).isEqualTo("资源不存在：/");
        assertThat(handler.onUnknownPath(nullPath).getDetail()).isEqualTo("资源不存在：/");
    }

    @Test
    @DisplayName("动词不对 → 405，点名收到的方法并列出支持哪些；列表缺失/为空都写未知")
    void methodNotSupportedListsSupportedMethods() {
        ProblemDetail withList = handler.onMethodNotSupported(
                new HttpRequestMethodNotSupportedException("DELETE", List.of("GET")));

        HttpRequestMethodNotSupportedException noList = mock(HttpRequestMethodNotSupportedException.class);
        when(noList.getMethod()).thenReturn("PUT");
        when(noList.getSupportedHttpMethods()).thenReturn(null);

        HttpRequestMethodNotSupportedException emptyList = mock(HttpRequestMethodNotSupportedException.class);
        when(emptyList.getMethod()).thenReturn("PATCH");
        when(emptyList.getSupportedHttpMethods()).thenReturn(Set.of());

        assertThat(withList.getStatus()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED.value());
        assertThat(withList.getTitle()).isEqualTo("请求方法不支持");
        assertThat(withList.getDetail()).isEqualTo("请求方法不支持：DELETE，该路径支持：[GET]");
        assertThat(handler.onMethodNotSupported(noList).getDetail())
                .isEqualTo("请求方法不支持：PUT，该路径支持：未知");
        assertThat(handler.onMethodNotSupported(emptyList).getDetail())
                .isEqualTo("请求方法不支持：PATCH，该路径支持：未知");
    }

    @Test
    @DisplayName("Content-Type 不对 → 415，点名收到的类型并列出接受哪些")
    void mediaTypeNotSupportedListsAcceptedTypes() {
        ProblemDetail withList = handler.onMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON)));
        ProblemDetail withoutList = handler.onMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException("不支持的媒体类型"));

        assertThat(withList.getStatus()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE.value());
        assertThat(withList.getTitle()).isEqualTo("Content-Type 不支持");
        assertThat(withList.getDetail()).contains("text/plain").contains("application/json");
        assertThat(withoutList.getDetail()).contains("未知");
    }

    @Test
    @DisplayName("请求体不可读 → 400，形状与参数校验失败的 400 一致（不是 Spring 默认体）")
    void unreadableBodyBecomesBadRequest() {
        ProblemDetail detail = handler.onUnreadableBody(mock(HttpMessageNotReadableException.class));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(detail.getTitle()).isEqualTo("请求体不合法");
        assertThat(detail.getDetail()).isEqualTo("请求体缺失或不是合法的 JSON");
    }

    @Test
    @DisplayName("Accept 满足不了 → 406，body 不再是空的，且仍是 ProblemDetail 形状")
    void notAcceptableAlwaysCarriesBody() {
        ResponseEntity<byte[]> withList = handler.onNotAcceptable(
                new HttpMediaTypeNotAcceptableException(List.of(MediaType.TEXT_PLAIN)));
        ResponseEntity<byte[]> withoutList = handler.onNotAcceptable(
                new HttpMediaTypeNotAcceptableException("无法协商"));

        String body = new String(withList.getBody(), StandardCharsets.UTF_8);

        assertThat(withList.getStatusCode()).isEqualTo(HttpStatus.NOT_ACCEPTABLE);
        assertThat(withList.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(body).contains("\"status\":406").contains("无法满足 Accept").contains("text/plain");
        assertThat(new String(withoutList.getBody(), StandardCharsets.UTF_8)).contains("未知");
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