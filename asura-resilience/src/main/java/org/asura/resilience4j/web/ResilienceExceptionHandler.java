package org.asura.resilience4j.web;

import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.ratelimiter.RequestNotPermitted;
import org.asura.exception.RateLimitedException;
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
import java.util.List;
import java.util.Map;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeoutException;

/**
 * 把"保护性拒绝"翻译成正确的 HTTP 状态码，并保证本模块所有错误出口是同一套信封。
 *
 * <p>原始代码里没有一个 controller 处理这些异常，于是"限流拒绝"直接冒成 500。
 * 这在实际系统里是有害的：调用方看到 500 会当成服务故障，可能立刻重试（加剧过载）
 * 或者上报熔断，而真实的语义是"你太快了，请退避"——应该是 429。
 *
 * <ul>
 *   <li>限流 / 舱壁满 / 线程池拒绝 / Sentinel 流控 → 429 Too Many Requests，并在 <b>响应头</b> 带 {@code Retry-After}；</li>
 *   <li>熔断打开 / 调用超时 → 503 Service Unavailable；</li>
 *   <li>框架层的 404 / 405 / 415 / 406 走父类，但标题、{@code type}、{@code instance} 由本类统一改写；</li>
 *   <li>其余未预期异常 → 500，且不把异常 message 回给调用方。</li>
 * </ul>
 *
 * <p>继承 {@link ResponseEntityExceptionHandler} 是为了让 404/405/415/406 也进这套信封：
 * 只写业务异常处理器的 advice 会把这几类请求放进容器 {@code /error}，
 * 于是同一个服务的错误响应出现两种形状——一条带堆栈的 JSON（含 {@code trace}），一条 problem+json。
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ResilienceExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ResilienceExceptionHandler.class);

    private static final int RETRY_AFTER_SECONDS = 1;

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

    @ExceptionHandler({RequestNotPermitted.class, BulkheadFullException.class,
            RejectedExecutionException.class, RateLimitedException.class})
    public ResponseEntity<ProblemDetail> handleTooManyRequests(RuntimeException e) {
        int retryAfter = e instanceof RateLimitedException limited
                ? limited.getRetryAfterSeconds() : RETRY_AFTER_SECONDS;
        log.warn("请求被保护策略拒绝：{}", e.getMessage());
        ProblemDetail detail = problem(HttpStatus.TOO_MANY_REQUESTS, "请求过于频繁，请退避后重试", null);
        detail.setProperty("retryAfterSeconds", retryAfter);
        // 只把秒数塞进 body 是不够的：按 HTTP 语义，退避时长在 Retry-After 头里，
        // 标准客户端（Spring 自己的重试支持、网关、各家 SDK）读的是头，不是 body 里的私有字段。
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfter))
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(detail);
    }

    // 参数必须是 Exception 而不是 RuntimeException：TimeoutException 是受检异常，
    // 用 RuntimeException 接不住，处理超时时会在这里二次抛错，503 根本返回不出去
    @ExceptionHandler({CallNotPermittedException.class, TimeoutException.class})
    public ResponseEntity<ProblemDetail> handleServiceUnavailable(Exception e) {
        log.warn("下游不可用或超时：{}", e.getMessage());
        return respond(problem(HttpStatus.SERVICE_UNAVAILABLE, "依赖服务暂时不可用", null));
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
                            : java.util.Arrays.asList(e.getSupportedMethods())), e.getMethod());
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