package org.asura.async.web.exception;

import org.asura.async.exception.AggregationTimeoutException;
import org.asura.async.exception.DownstreamFailureException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 错误响应（RFC 9457）。
 * <p>
 * 需要专门翻译的两类框架异常：
 * <ul>
 *   <li>{@link TaskRejectedException}：线程池满了要告诉调用方"现在不行，稍后重试"（503），
 *       而不是让它挂在请求上等到超时；光回 503 还不够，必须带 {@code Retry-After}——
 *       不带的话客户端只能立刻重试，正好再打满一次。</li>
 *   <li>404 / 405 / 406 / 415：父类默认实现回的是英文（{@code No static resource ...}、
 *       {@code Method 'PUT' is not supported.}），与业务错误的中文信封不是同一种语言。</li>
 * </ul>
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /**
     * 池满后建议等多久再试。1 秒是按"队列 100 条、8 个 worker、单个任务百毫秒级"估的粗值：
     * 队列排空要 1~2 秒，宁可给保守值让客户端退避，也别给 0 让它连打。
     */
    private static final int RETRY_AFTER_SECONDS = 1;

    /**
     * 聚合总闸超时：504。
     *
     * <p>不能混进 500。500 的意思是"我们的代码错了"，值班的人会去翻堆栈；504 的意思是
     * "依赖没在约定时间内回来"，该做的是看下游监控、决定要不要降级。两者告警去向都不一样。
     */
    @ExceptionHandler(AggregationTimeoutException.class)
    public ResponseEntity<ProblemDetail> handleAggregationTimeout(AggregationTimeoutException ex) {
        log.warn("聚合超时：{}", ex.getMessage());
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.GATEWAY_TIMEOUT, ex.getMessage());
        problem.setTitle("下游响应超时");
        return ResponseEntity.status(HttpStatus.GATEWAY_TIMEOUT).body(problem);
    }

    /**
     * 核心下游失败：502。
     *
     * <p>与 504（{@link AggregationTimeoutException}，"下游太慢"）、503（线程池满，"我们自己忙"）、
     * 500（"我们代码错了"）区分开——四种 5xx 的处置方向完全不同。响应体只说"依赖不可用"，
     * 不把下游的内部异常文案透给调用方；具体原因留在服务端日志里。
     */
    @ExceptionHandler(DownstreamFailureException.class)
    public ResponseEntity<ProblemDetail> handleDownstreamFailure(DownstreamFailureException ex) {
        log.warn("核心下游失败：{} 原因={}", ex.getMessage(), ex.getCause());
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_GATEWAY, "依赖服务暂时不可用，请稍后重试");
        problem.setTitle("下游调用失败");
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(problem);
    }

    @ExceptionHandler(TaskRejectedException.class)
    public ResponseEntity<ProblemDetail> handleTaskRejected(TaskRejectedException ex) {
        log.warn("异步线程池已满，拒绝任务：{}", ex.getMessage());
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.SERVICE_UNAVAILABLE, "服务繁忙，请稍后重试（建议 1 秒后重试）");
        problem.setTitle("异步任务被拒绝");
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(RETRY_AFTER_SECONDS))
                .body(problem);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
                                                                   HttpHeaders headers,
                                                                   HttpStatusCode status,
                                                                   WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "请求体无法解析，请检查 JSON 格式与字段类型");
        problem.setTitle("请求体格式错误");
        return ResponseEntity.status(status).headers(headers).body(problem);
    }

    /**
     * 校验失败要告诉调用方是哪一项错了，只回一个 400 等于让人猜。
     */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
                                                                  HttpHeaders headers,
                                                                  HttpStatusCode status,
                                                                  WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "请求参数校验未通过");
        problem.setTitle("参数校验失败");
        problem.setProperty("errors", ex.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .toList());
        return ResponseEntity.status(status).headers(headers).body(problem);
    }

    /**
     * 框架自己抛的 4xx（没匹配到资源、方法不支持、媒体类型不支持/不可接受）统一译成中文。
     *
     * <p>不覆写这个方法，父类默认实现就是 {@code title=getReasonPhrase()}、{@code detail=异常原文}：
     * 实测 404 回 {@code "No static resource api/nope."}、405 回 {@code "Method 'PUT' is not supported."}、
     * 415 回 {@code "Content-Type 'text/plain;charset=UTF-8' is not supported."}、406 回
     * {@code "Acceptable representations: [...]"}，全是英文。
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
                                                             HttpStatusCode statusCode, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(statusCode, frameworkDetail(ex, statusCode));
        problem.setTitle(titleOf(statusCode));
        return ResponseEntity.status(statusCode).headers(headers).body(problem);
    }

    private static String titleOf(HttpStatusCode statusCode) {
        return switch (statusCode.value()) {
            case 400 -> "请求参数不合法";
            case 404 -> "资源不存在";
            case 405 -> "请求方法不支持";
            case 406 -> "无法满足 Accept";
            case 415 -> "Content-Type 不支持";
            default -> statusCode.is5xxServerError() ? "服务端错误" : "请求无法完成";
        };
    }

    private static String frameworkDetail(Exception ex, HttpStatusCode statusCode) {
        if (ex instanceof NoResourceFoundException notFound) {
            String path = notFound.getResourcePath();
            return "资源不存在：" + (path.startsWith("/") ? path : "/" + path);
        }
        if (ex instanceof HttpRequestMethodNotSupportedException method) {
            return "请求方法不支持：" + method.getMethod();
        }
        if (ex instanceof HttpMediaTypeNotSupportedException mediaType) {
            return "Content-Type 不支持：" + mediaType.getContentType();
        }
        if (ex instanceof HttpMediaTypeNotAcceptableException) {
            return "Accept 无法满足：该路径只提供 application/json";
        }
        return "请求未能完成：HTTP " + statusCode.value();
    }
}