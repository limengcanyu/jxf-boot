package org.asura.rocketmq.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.lang.reflect.Method;
import org.asura.rocketmq.exception.ParcelNotFoundException;
import org.asura.rocketmq.exception.TracePublishException;
import org.asura.rocketmq.exception.TraceRejectedException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;

/**
 * 状态码的划分是有意的：请求问题（400/404）和中间件不可用（503）要分开，
 * 后者调用方应该重试，前者重试多少次都没用。混成 500 会让调用方直接放弃。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    @DisplayName("业务规则不满足 → 400，标题「轨迹不合法」")
    void rejected() {
        ProblemDetail detail = handler.onRejected(new TraceRejectedException("EXCEPTION 状态请走 /alerts 接口"));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(detail.getTitle()).isEqualTo("轨迹不合法");
        assertThat(detail.getDetail()).contains("/alerts");
    }

    @Test
    @DisplayName("运单不存在 → 404")
    void notFound() {
        ProblemDetail detail = handler.onNotFound(new ParcelNotFoundException("WB-X"));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(detail.getTitle()).isEqualTo("运单不存在");
        assertThat(detail.getDetail()).contains("WB-X");
    }

    @Test
    @DisplayName("字段校验失败 → 400，逐条列出「字段 + 原因」，多条用分号拼")
    void invalidRequest() throws Exception {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "traceRecordRequest");
        binding.addError(new FieldError("traceRecordRequest", "sequence", "must be greater than 0"));
        binding.addError(new FieldError("traceRecordRequest", "location", "must not be blank"));
        Method method = String.class.getDeclaredMethod("substring", int.class);
        MethodArgumentNotValidException exception =
                new MethodArgumentNotValidException(new MethodParameter(method, 0), binding);

        ProblemDetail detail = handler.onInvalidRequest(exception);

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(detail.getDetail())
                .contains("sequence must be greater than 0")
                .contains("location must not be blank");
    }

    @Test
    @DisplayName("校验失败但没有字段级错误时给兜底文案，不能返回空 detail")
    void invalidRequestWithoutFieldErrors() throws Exception {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "traceRecordRequest");
        Method method = String.class.getDeclaredMethod("substring", int.class);
        MethodArgumentNotValidException exception =
                new MethodArgumentNotValidException(new MethodParameter(method, 0), binding);

        assertThat(handler.onInvalidRequest(exception).getDetail()).isEqualTo("请求参数不合法");
    }

    @Test
    @DisplayName("请求体不是合法 JSON → 400，并提示检查 status 取值")
    void unreadableBody() {
        ProblemDetail detail = handler.onUnreadable(new HttpMessageNotReadableException(
                "bad json", mock(org.springframework.http.HttpInputMessage.class)));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(detail.getTitle()).isEqualTo("请求体不合法");
        assertThat(detail.getDetail()).contains("status");
    }

    @Test
    @DisplayName("broker 不可用 → 503，且不把内部细节（namesrv 地址、异常栈）泄露给调用方")
    void publishFailure() {
        ProblemDetail detail = handler.onPublishFailure(
                new TracePublishException("发送轨迹失败: waybillNo=WB-1, namesrv=127.0.0.1:9876"));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE.value());
        assertThat(detail.getTitle()).isEqualTo("发送失败");
        assertThat(detail.getDetail()).doesNotContain("namesrv").contains("稍后重试");
    }
}