package org.asura.guava;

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
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 限流拒绝必须是 429 + Retry-After，而不是 500；同时整个服务的错误出口必须是同一套信封。
 *
 * <p>这里错一个，调用方的行为就全错：限流被写成 200，对方会一直重试（加剧过载）；
 * 限流被写成 500，对方会当成服务故障去上报熔断。另一半是信封——只写业务异常的 advice
 * 会把 404/405/415/406 交给容器 {@code /error}，同一个服务于是有两条错误形状。
 */
class RateLimitExceptionHandlerTest {

    private final RateLimitExceptionHandler handler = new RateLimitExceptionHandler();

    @Test
    @DisplayName("限流异常 → 429 + problem+json + Retry-After，业务文案落在 detail")
    void mapsToTooManyRequests() {
        ResponseEntity<ProblemDetail> response =
                handler.handle(new RateLimitExceededException("当前排队人数较多"), request("GET", "/limit/manual"));

        assertThat(response.getStatusCode().value()).isEqualTo(429);
        assertThat(response.getHeaders().getFirst("Retry-After")).as("单参构造器兜底 1 秒").isEqualTo("1");
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);

        ProblemDetail detail = response.getBody();
        assertThat(detail.getTitle()).isEqualTo("请求被限流");
        assertThat(detail.getDetail()).isEqualTo("当前排队人数较多");
        assertThat(detail.getType()).hasToString("about:blank");
        assertThat(detail.getInstance()).hasToString("/limit/manual");
        assertThat(detail.getProperties()).containsEntry("retryAfterSeconds", 1L);
    }

    @Test
    @DisplayName("Retry-After 取异常里的建议值，不是写死的 1 秒")
    void retryAfterComesFromTheException() {
        ResponseEntity<ProblemDetail> response =
                handler.handle(new RateLimitExceededException("每两秒一个令牌", 2L), request("GET", "/limit/custom-msg"));

        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("2");
        assertThat(response.getBody().getProperties()).containsEntry("retryAfterSeconds", 2L);
    }

    @Test
    @DisplayName("未预期异常 → 500，且不把原始 message 回给调用方")
    void unexpectedBecomes500WithoutLeakingMessage() {
        ResponseEntity<ProblemDetail> response = handler.handleUnexpected(
                new IllegalStateException("jdbc:mysql://10.0.0.9:3306 with password"), request("GET", "/limit/manual"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody().getTitle()).isEqualTo("服务内部错误");
        assertThat(response.getBody().getDetail()).isEqualTo("服务内部错误");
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
        assertThat(detail.getInstance()).hasToString("/api/nope");
    }

    @Test
    @DisplayName("405 的 detail 说清支持哪些方法，且保留 Allow 头")
    void methodNotAllowedExplainsSupportedMethods() {
        HttpHeaders headers = new HttpHeaders();
        headers.setAllow(Set.of(HttpMethod.GET));

        ResponseEntity<Object> response = handler.handleExceptionInternal(
                new HttpRequestMethodNotSupportedException("POST", List.of("GET")),
                null, headers, HttpStatus.METHOD_NOT_ALLOWED, request("POST", "/limit/annotated"));

        ProblemDetail detail = (ProblemDetail) response.getBody();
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
                new HttpMediaTypeNotAcceptableException(List.of(MediaType.TEXT_PLAIN)),
                null, new HttpHeaders(), HttpStatus.NOT_ACCEPTABLE, request("GET", "/x"));

        ProblemDetail detail = (ProblemDetail) response.getBody();
        assertThat(detail.getTitle()).isEqualTo("响应类型不可接受");
        assertThat(detail.getDetail()).contains("text/plain");
    }

    private static ServletWebRequest request(String method, String uri) {
        return new ServletWebRequest(new MockHttpServletRequest(method, uri));
    }
}