package org.asura.async.web.exception;

import org.asura.async.exception.AggregationTimeoutException;
import org.asura.async.exception.DownstreamFailureException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * 错误出口：线程池满要翻译成 503，框架 4xx 要翻译成中文。
 *
 * <p>不翻译 {@code TaskRejectedException} 的话 Spring 会把它当成普通运行时异常 → 500，调用方会去查
 * "服务是不是崩了"，而实际上只是"现在忙"。这个区别决定了上游重试策略完全不一样。
 * 光回 503 也不够：没有 {@code Retry-After}，客户端只能立刻重试，正好再打满一次。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    @DisplayName("TaskRejectedException 映射为 503，并给出可读 detail")
    void taskRejectedBecomes503() {
        ResponseEntity<ProblemDetail> response = handler.handleTaskRejected(new TaskRejectedException("池满"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        ProblemDetail problem = response.getBody();
        assertThat(problem).isNotNull();
        assertThat(problem.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE.value());
        assertThat(problem.getTitle()).isEqualTo("异步任务被拒绝");
        assertThat(problem.getDetail()).contains("稍后重试");
    }

    @Test
    @DisplayName("聚合总闸超时映射为 504（不是 500），标题说明是下游慢")
    void aggregationTimeoutBecomes504() {
        ResponseEntity<ProblemDetail> response = handler.handleAggregationTimeout(
                new AggregationTimeoutException("订单概览聚合超时（50ms 内未取齐下游），orderNo=O-1"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.GATEWAY_TIMEOUT);
        assertThat(response.getBody().getTitle()).isEqualTo("下游响应超时");
        assertThat(response.getBody().getDetail()).contains("O-1");
    }

    @Test
    @DisplayName("核心下游失败映射为 502（不是 500），且不把下游内部文案透给调用方")
    void downstreamFailureBecomes502() {
        ResponseEntity<ProblemDetail> response = handler.handleDownstreamFailure(
                new DownstreamFailureException("订单概览核心下游调用失败，orderNo=O-1",
                        new IllegalStateException("客户服务不可用（模拟）：O-1")));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(response.getBody().getTitle()).isEqualTo("下游调用失败");
        assertThat(response.getBody().getDetail())
                .isEqualTo("依赖服务暂时不可用，请稍后重试")
                .doesNotContain("客户服务不可用", "O-1");
    }

    @Test
    @DisplayName("503 必须带 Retry-After，否则客户端只能立刻重试")
    void taskRejectedCarriesRetryAfter() {
        ResponseEntity<ProblemDetail> response = handler.handleTaskRejected(new TaskRejectedException("池满"));

        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
    }

    @Test
    @DisplayName("框架 404：中文标题 + 路径补前导斜杠")
    void frameworkNotFoundIsChinese() {
        ProblemDetail problem = body(handler.handleExceptionInternal(
                new NoResourceFoundException(HttpMethod.GET, "api/nope", "api/nope"),
                null, new HttpHeaders(), HttpStatus.NOT_FOUND, mock(WebRequest.class)));

        assertThat(problem.getTitle()).isEqualTo("资源不存在");
        assertThat(problem.getDetail()).isEqualTo("资源不存在：/api/nope");
    }

    @Test
    @DisplayName("路径已带前导斜杠时不重复加")
    void frameworkNotFoundKeepsSingleSlash() {
        ProblemDetail problem = body(handler.handleExceptionInternal(
                new NoResourceFoundException(HttpMethod.GET, "/api/x", "/api/x"),
                null, new HttpHeaders(), HttpStatus.NOT_FOUND, mock(WebRequest.class)));

        assertThat(problem.getDetail()).isEqualTo("资源不存在：/api/x");
    }

    @Test
    @DisplayName("框架 405 / 415 / 406 都译成中文，且不再出现异常原文")
    void otherFrameworkErrorsAreChinese() {
        ProblemDetail methodNotAllowed = body(handler.handleExceptionInternal(
                new HttpRequestMethodNotSupportedException("PUT"),
                null, new HttpHeaders(), HttpStatus.METHOD_NOT_ALLOWED, mock(WebRequest.class)));
        assertThat(methodNotAllowed.getTitle()).isEqualTo("请求方法不支持");
        assertThat(methodNotAllowed.getDetail()).isEqualTo("请求方法不支持：PUT");

        ProblemDetail unsupported = body(handler.handleExceptionInternal(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of()),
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
    @DisplayName("校验失败不只回 400：标题写清楚是参数校验失败，errors 指明是哪一项")
    void validationFailureNamesTheField() {
        org.springframework.validation.BeanPropertyBindingResult binding =
                new org.springframework.validation.BeanPropertyBindingResult(
                        new org.asura.async.web.dto.AuditRequest("", "rock"), "auditRequest");
        binding.rejectValue("reason", "NotBlank", "审计原因不能为空");
        var ex = new org.springframework.web.bind.MethodArgumentNotValidException(null, binding);

        ProblemDetail problem = body(handler.handleMethodArgumentNotValid(
                ex, new HttpHeaders(), HttpStatus.BAD_REQUEST, mock(WebRequest.class)));

        assertThat(problem.getTitle())
                .as("删掉 setTitle 之后这里会退回框架默认的「Bad Request」英文标题")
                .isEqualTo("参数校验失败");
        assertThat(problem.getDetail()).isEqualTo("请求参数校验未通过");
        assertThat(problem.getProperties().get("errors"))
                .isEqualTo(List.of("reason: 审计原因不能为空"));
    }

    @Test
    @DisplayName("没有专门分支的状态码走兜底文案：带上状态码，不是空字符串")
    void unexpectedStatusFallsBackToStatusCode() {
        ProblemDetail problem = body(handler.handleExceptionInternal(new IllegalStateException("x"),
                null, new HttpHeaders(), HttpStatus.TOO_MANY_REQUESTS, mock(WebRequest.class)));

        assertThat(problem.getDetail())
                .as("返回空字符串时调用方只看到一个没有 detail 的 RFC 9457 体")
                .isEqualTo("请求未能完成：HTTP 429");
    }

    @Test
    @DisplayName("其它 4xx / 5xx 兜底也是中文")
    void otherStatusesFallBackToChinese() {
        assertThat(body(handler.handleExceptionInternal(new IllegalStateException("x"),
                null, new HttpHeaders(), HttpStatus.BAD_REQUEST, mock(WebRequest.class))).getTitle())
                .isEqualTo("请求参数不合法");
        assertThat(body(handler.handleExceptionInternal(new IllegalStateException("x"),
                null, new HttpHeaders(), HttpStatus.CONFLICT, mock(WebRequest.class))).getTitle())
                .isEqualTo("请求无法完成");
        assertThat(body(handler.handleExceptionInternal(new IllegalStateException("x"),
                null, new HttpHeaders(), HttpStatus.INTERNAL_SERVER_ERROR, mock(WebRequest.class))).getTitle())
                .isEqualTo("服务端错误");
    }

    private static ProblemDetail body(ResponseEntity<Object> response) {
        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem).isNotNull();
        return problem;
    }
}