package org.asura.resilience4j.web;

import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.ratelimiter.RequestNotPermitted;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.concurrent.TimeoutException;

/**
 * 把 resilience4j 的"保护性拒绝"翻译成正确的 HTTP 状态码。
 *
 * <p>原始代码里没有一个 controller 处理这些异常，于是"限流拒绝"直接冒成 500。
 * 这在实际系统里是有害的：调用方看到 500 会当成服务故障，可能立刻重试（加剧过载）
 * 或者上报熔断，而真实的语义是"你太快了，请退避"——应该是 429。
 *
 * <ul>
 *   <li>限流 / 舱壁满 → 429 Too Many Requests，附 {@code Retry-After}；</li>
 *   <li>熔断打开 / 调用超时 → 503 Service Unavailable。</li>
 * </ul>
 */
@RestControllerAdvice
public class ResilienceExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ResilienceExceptionHandler.class);

    @ExceptionHandler({RequestNotPermitted.class, BulkheadFullException.class})
    public ProblemDetail handleTooManyRequests(RuntimeException e) {
        log.warn("请求被保护策略拒绝：{}", e.getMessage());
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS, "请求过于频繁，请退避后重试");
        detail.setTitle("Too Many Requests");
        detail.setProperty("retryAfterSeconds", 1);
        return detail;
    }

    // 参数必须是 Exception 而不是 RuntimeException：TimeoutException 是受检异常，
    // 用 RuntimeException 接不住，处理超时时会在这里二次抛错，503 根本返回不出去
    @ExceptionHandler({CallNotPermittedException.class, TimeoutException.class})
    public ProblemDetail handleServiceUnavailable(Exception e) {
        log.warn("下游不可用或超时：{}", e.getMessage());
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "依赖服务暂时不可用");
        detail.setTitle("Service Unavailable");
        return detail;
    }
}
