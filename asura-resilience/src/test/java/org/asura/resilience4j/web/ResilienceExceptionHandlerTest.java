package org.asura.resilience4j.web;

import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RequestNotPermitted;
import org.asura.exception.RateLimitedException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 把"保护性拒绝"翻译成 HTTP 状态码，并钉住整个服务的错误信封。
 *
 * <p>这里错一个，调用方的行为就全错：限流被写成 500，对方会当成服务故障立刻重试（加剧过载）
 * 或上报熔断；真实语义是"你太快了，请退避"，必须是 429。另一半是信封本身：
 * 只写业务异常处理器的 advice 会把 404 / 405 / 415 / 406 交给容器 {@code /error}，
 * 同一个服务于是有两条错误形状（一条带堆栈，一条 problem+json）。
 */
class ResilienceExceptionHandlerTest {

    private final ResilienceExceptionHandler handler = new ResilienceExceptionHandler();

    @Test
    @DisplayName("限流拒绝 → 429，body 带可重试秒数，响应头带 Retry-After")
    void rateLimitedBecomes429() {
        RequestNotPermitted ex = RequestNotPermitted.createRequestNotPermitted(RateLimiter.ofDefaults("backendA"));

        ResponseEntity<ProblemDetail> response = handler.handleTooManyRequests(ex);
        ProblemDetail detail = response.getBody();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(detail.getTitle()).isEqualTo("请求被限流");
        assertThat(detail.getType()).hasToString("about:blank");
        assertThat(detail.getDetail()).contains("退避");
        assertThat(detail.getProperties()).containsEntry("retryAfterSeconds", 1);
        // 关键：标准客户端读的是头，body 里的私有字段它们不认
        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("1");
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    @DisplayName("舱壁满同样是 429：并发数被占满不是服务故障")
    void bulkheadFullBecomes429() {
        BulkheadFullException ex = BulkheadFullException.createBulkheadFullException(Bulkhead.ofDefaults("bulkheadA"));

        ResponseEntity<ProblemDetail> response = handler.handleTooManyRequests(ex);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("1");
    }

    @Test
    @DisplayName("线程池拒绝执行也是 429：过载要退避，不能变成 500")
    void rejectedExecutionBecomes429() {
        ResponseEntity<ProblemDetail> response =
                handler.handleTooManyRequests(new RejectedExecutionException("pool saturated"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("1");
    }

    @Test
    @DisplayName("Sentinel 流控与 resilience4j 同一个出口：429，且用异常里自带的退避秒数")
    void sentinelRejectionSharesTheSameEnvelope() {
        ResponseEntity<ProblemDetail> response =
                handler.handleTooManyRequests(new RateLimitedException("Sentinel 流控拒绝了资源 sayHello", 3));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("3");
        assertThat(response.getBody().getTitle()).isEqualTo("请求被限流");
        assertThat(response.getBody().getProperties()).containsEntry("retryAfterSeconds", 3);
    }

    @Test
    @DisplayName("熔断打开 → 503，让调用方知道是下游不可用")
    void circuitOpenBecomes503() {
        CallNotPermittedException ex =
                CallNotPermittedException.createCallNotPermittedException(CircuitBreaker.ofDefaults("backendA"));

        ResponseEntity<ProblemDetail> response = handler.handleServiceUnavailable(ex);
        ProblemDetail detail = response.getBody();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(detail.getTitle()).isEqualTo("依赖服务不可用");
        assertThat(detail.getDetail()).contains("不可用");
    }

    @Test
    @DisplayName("超时也是 503")
    void timeoutBecomes503() {
        ResponseEntity<ProblemDetail> response = handler.handleServiceUnavailable(new TimeoutException("read timed out"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    @DisplayName("未预期异常 → 500，且不把原始 message 回给调用方")
    void unexpectedBecomes500WithoutLeakingMessage() {
        ServletWebRequest request = request("GET", "/hello/rock");

        ResponseEntity<ProblemDetail> response =
                handler.handleUnexpected(new IllegalStateException("jdbc:mysql://10.0.0.9:3306 with password"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody().getTitle()).isEqualTo("服务内部错误");
        assertThat(response.getBody().getDetail()).isEqualTo("服务内部错误");
        assertThat(response.getBody().getInstance()).hasToString("/hello/rock");
        assertThat(response.getBody().toString()).doesNotContain("10.0.0.9", "password");
    }

    @Test
    @DisplayName("404 由父类接住，但标题、type、instance 都进统一信封")
    void notFoundUsesSameEnvelope() {
        ResponseEntity<Object> response = handler.handleExceptionInternal(
                new NoResourceFoundException(HttpMethod.GET, "/api/nope", "static"),
                null, new HttpHeaders(), HttpStatus.NOT_FOUND, request("GET", "/api/nope"));

        ProblemDetail detail = (ProblemDetail) response.getBody();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(detail.getTitle()).isEqualTo("资源不存在");
        assertThat(detail.getType()).hasToString("about:blank");
        assertThat(detail.getInstance()).hasToString("/api/nope");
    }

    @Test
    @DisplayName("405 的 detail 说清支持哪些方法，且保留 Allow 头")
    void methodNotAllowedExplainsSupportedMethods() {
        HttpHeaders headers = new HttpHeaders();
        headers.setAllow(java.util.Set.of(HttpMethod.GET));

        ResponseEntity<Object> response = handler.handleExceptionInternal(
                new HttpRequestMethodNotSupportedException("POST", List.of("GET")),
                null, headers, HttpStatus.METHOD_NOT_ALLOWED, request("POST", "/ratelimiter/limiter1"));

        ProblemDetail detail = (ProblemDetail) response.getBody();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(response.getHeaders().getAllow()).containsExactly(HttpMethod.GET);
        assertThat(detail.getDetail()).isEqualTo("该接口只支持 GET，收到 POST");
        assertThat(detail.getTitle()).isEqualTo("请求方法不支持");
    }

    @Test
    @DisplayName("415 的 detail 说清收到了什么类型")
    void unsupportedMediaTypeExplainsReceivedType() {
        ResponseEntity<Object> response = handler.handleExceptionInternal(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON)),
                null, new HttpHeaders(), HttpStatus.UNSUPPORTED_MEDIA_TYPE, request("POST", "/x"));

        ProblemDetail detail = (ProblemDetail) response.getBody();
        assertThat(detail.getTitle()).isEqualTo("请求体类型不支持");
        assertThat(detail.getDetail()).isEqualTo("请求体只接受 application/json/application/*+json，收到 text/plain");
    }

    @Test
    @DisplayName("406 的 detail 列出服务端能产出的类型")
    void notAcceptableListsProducibleTypes() {
        ResponseEntity<Object> response = handler.handleExceptionInternal(
                new HttpMediaTypeNotAcceptableException(List.of(MediaType.APPLICATION_JSON)),
                null, new HttpHeaders(), HttpStatus.NOT_ACCEPTABLE, request("GET", "/x"));

        ProblemDetail detail = (ProblemDetail) response.getBody();
        assertThat(detail.getTitle()).isEqualTo("响应类型不可接受");
        assertThat(detail.getDetail()).contains("application/json");
    }

    private static ServletWebRequest request(String method, String uri) {
        return new ServletWebRequest(new MockHttpServletRequest(method, uri));
    }
}