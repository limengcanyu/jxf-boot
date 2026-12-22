package org.asura.guava;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.Nullable;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * 限流拒绝统一转成 429 + Retry-After，并保证本模块所有错误出口是同一套信封。
 *
 * <p>不再直接往 HttpServletResponse 里写字符串：那样状态码和响应体格式都脱离全局约定，
 * 前端也无法区分"限流"与"服务异常"。
 *
 * <p>为什么继承 {@link ResponseEntityExceptionHandler}：只写业务异常分支的 advice 不接
 * 404/405/415/406，它们会落进容器 {@code /error}，返回 {@code {"timestamp","error":"Not Found",
 * "trace":"…整条堆栈…"}}——同一个服务两条错误形状，一条还带框架堆栈。
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RateLimitExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(RateLimitExceptionHandler.class);

    /** 标题固定为中文：{@code getReasonPhrase()} 是给日志看的英文短语，不该出现在面向调用方的契约里。 */
    private static final Map<Integer, String> TITLES = Map.of(
            400, "请求不合法",
            404, "资源不存在",
            405, "请求方法不支持",
            406, "响应类型不可接受",
            415, "请求体类型不支持",
            429, "请求被限流",
            500, "服务内部错误",
            503, "依赖服务不可用");

    @ExceptionHandler(RateLimitExceededException.class)
    public ResponseEntity<ProblemDetail> handle(RateLimitExceededException ex, ServletWebRequest request) {
        long retryAfter = ex.getRetryAfterSeconds();
        log.warn("限流拒绝：{}，建议 {} 秒后重试", ex.getMessage(), retryAfter);
        // detail 用注解/调用处给的业务文案（msg 是可配置的），
        // 但状态码、标题、type、instance、Retry-After 头由这里统一，不允许各处自定义
        ProblemDetail detail = problem(HttpStatus.TOO_MANY_REQUESTS, ex.getMessage(), request);
        detail.setProperty("retryAfterSeconds", retryAfter);
        // 退避时长按 HTTP 语义在头里，标准客户端（网关、SDK、Spring 自己的重试支持）读的是头
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, Long.toString(retryAfter))
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(detail);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(Exception e, ServletWebRequest request) {
        // 只记日志、不回给调用方：异常 message 里常有下游地址、SQL、甚至凭据
        log.error("未预期的服务端异常：{}", e.toString(), e);
        return respond(problem(HttpStatus.INTERNAL_SERVER_ERROR, "服务内部错误", request));
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, @Nullable Object body,
                                                             HttpHeaders headers, HttpStatusCode statusCode,
                                                             WebRequest request) {
        ProblemDetail detail = problem(statusCode, describe(ex),
                request instanceof ServletWebRequest servlet ? servlet : null);
        return ResponseEntity.status(statusCode).headers(headers)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(detail);
    }

    private static String describe(Exception ex) {
        return switch (ex) {
            case HttpRequestMethodNotSupportedException e ->
                    "该接口只支持 %s，收到 %s".formatted(join(e.getSupportedMethods() == null ? null
                            : Arrays.asList(e.getSupportedMethods())), e.getMethod());
            case HttpMediaTypeNotSupportedException e ->
                    "请求体只接受 application/json/application/*+json，收到 %s".formatted(e.getContentType());
            case HttpMediaTypeNotAcceptableException e -> "客户端不接受服务端能产出的任何类型：%s"
                    .formatted(join(e.getSupportedMediaTypes() == null ? null
                            : e.getSupportedMediaTypes().stream().map(String::valueOf).toList()));
            case null, default -> null;
        };
    }

    private static String join(List<String> values) {
        return values == null || values.isEmpty() ? "（未声明）" : String.join("/", values);
    }

    private static ProblemDetail problem(HttpStatusCode status, @Nullable String detailMessage,
                                         @Nullable ServletWebRequest request) {
        ProblemDetail detail = ProblemDetail.forStatus(status);
        detail.setTitle(TITLES.getOrDefault(status.value(), "请求失败"));
        if (detailMessage != null) {
            detail.setDetail(detailMessage);
        }
        // forStatus 给的 type 是 about:blank，显式写一遍，免得有人以为"没设置就是没类型"
        detail.setType(URI.create("about:blank"));
        if (request != null) {
            detail.setInstance(URI.create(request.getRequest().getRequestURI()));
        }
        return detail;
    }

    private static ResponseEntity<ProblemDetail> respond(ProblemDetail detail) {
        return ResponseEntity.status(detail.getStatus())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(detail);
    }
}