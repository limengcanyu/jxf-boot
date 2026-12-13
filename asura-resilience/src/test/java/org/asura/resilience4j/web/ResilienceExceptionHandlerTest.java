package org.asura.resilience4j.web;

import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RequestNotPermitted;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 把"保护性拒绝"翻译成 HTTP 状态码。
 *
 * <p>这里错一个，调用方的行为就全错：限流被写成 500，对方会当成服务故障立刻重试（加剧过载）
 * 或上报熔断；真实语义是"你太快了，请退避"，必须是 429。
 */
class ResilienceExceptionHandlerTest {

    private final ResilienceExceptionHandler handler = new ResilienceExceptionHandler();

    @Test
    @DisplayName("限流拒绝 → 429，并带上可重试秒数")
    void rateLimitedBecomes429() {
        RequestNotPermitted ex = RequestNotPermitted.createRequestNotPermitted(RateLimiter.ofDefaults("backendA"));

        ProblemDetail detail = handler.handleTooManyRequests(ex);

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS.value());
        assertThat(detail.getTitle()).isEqualTo("Too Many Requests");
        assertThat(detail.getDetail()).contains("退避");
        assertThat(detail.getProperties()).containsEntry("retryAfterSeconds", 1);
    }

    @Test
    @DisplayName("舱壁满同样是 429：并发数被占满不是服务故障")
    void bulkheadFullBecomes429() {
        BulkheadFullException ex = BulkheadFullException.createBulkheadFullException(Bulkhead.ofDefaults("bulkheadA"));

        ProblemDetail detail = handler.handleTooManyRequests(ex);

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS.value());
    }

    @Test
    @DisplayName("熔断打开 → 503，让调用方知道是下游不可用")
    void circuitOpenBecomes503() {
        CallNotPermittedException ex =
                CallNotPermittedException.createCallNotPermittedException(CircuitBreaker.ofDefaults("backendA"));

        ProblemDetail detail = handler.handleServiceUnavailable(ex);

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE.value());
        assertThat(detail.getTitle()).isEqualTo("Service Unavailable");
        assertThat(detail.getDetail()).contains("不可用");
    }

    @Test
    @DisplayName("超时也是 503")
    void timeoutBecomes503() {
        ProblemDetail detail = handler.handleServiceUnavailable(new TimeoutException("read timed out"));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE.value());
    }
}