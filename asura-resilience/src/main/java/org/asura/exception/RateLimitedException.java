package org.asura.exception;

/**
 * "保护性拒绝"的统一业务异常。
 *
 * <p>两个限流组件（resilience4j 与 Sentinel）要被翻译成同一个 HTTP 语义。resilience4j 拒绝时抛的是
 * 它自己的异常，Sentinel 的 {@code blockHandler} 却只是"返回一段友好文案"——注解方式下控制器照常
 * 返回 200，调用方和网关都以为成功，埋点里全是成功请求，实际全是被拦下的流量。
 *
 * <p>所以 blockHandler 里改成抛这个异常，由
 * {@link org.asura.resilience4j.web.ResilienceExceptionHandler} 统一翻成 429 + {@code Retry-After}。
 */
public class RateLimitedException extends RuntimeException {

    private final int retryAfterSeconds;

    public RateLimitedException(String message, int retryAfterSeconds) {
        super(message);
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public int getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}