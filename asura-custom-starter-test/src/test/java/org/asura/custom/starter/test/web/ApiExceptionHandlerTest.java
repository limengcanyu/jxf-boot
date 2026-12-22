package org.asura.custom.starter.test.web;

import org.asura.custom.starter.test.exception.AcmeDisabledException;
import org.asura.custom.starter.test.exception.ApiException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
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
 * 错误响应必须是同一套 problem+json，且不泄漏内部细节。
 *
 * <p>这个模块是 starter 的使用方样例，它的错误响应就是"使用者照着抄的模板"——
 * 样例里带堆栈，抄出去的服务就都带堆栈。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    @DisplayName("业务异常带自己的状态码，标题用中文，detail 用业务文案")
    void apiExceptionKeepsItsStatus() {
        ResponseEntity<ProblemDetail> response = handler.handleApiException(
                new ApiException(HttpStatus.CONFLICT, "acme 已经在使用了"), request("POST", "/api/acme/sign"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        ProblemDetail detail = response.getBody();
        // 409 不在标题表里，走兜底标题——也比英文 reason phrase 好
        assertThat(detail.getTitle()).isEqualTo("请求失败");
        assertThat(detail.getDetail()).isEqualTo("acme 已经在使用了");
        assertThat(detail.getType()).hasToString("about:blank");
        assertThat(detail.getInstance()).hasToString("/api/acme/sign");
    }

    @Test
    @DisplayName("开关关掉是 503 而不是 500：这是暂时不可用，不是代码错了")
    void disabledStaysServiceUnavailable() {
        ResponseEntity<ProblemDetail> response =
                handler.handleApiException(new AcmeDisabledException(), request("GET", "/api/acme/location"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody().getTitle()).isEqualTo("依赖服务不可用");
        assertThat(response.getBody().getDetail()).contains("acme.enabled=false");
    }

    @Test
    @DisplayName("参数错 400，标题中文，detail 是调用方能看懂的文案")
    void illegalArgumentBecomes400() {
        ResponseEntity<ProblemDetail> response =
                handler.handleIllegalArgument(new IllegalArgumentException("payload 不能为空"), request("POST", "/api/acme/sign"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().getTitle()).isEqualTo("请求不合法");
        assertThat(response.getBody().getDetail()).isEqualTo("payload 不能为空");
    }

    @Test
    @DisplayName("依赖未就绪 503")
    void illegalStateBecomes503() {
        ResponseEntity<ProblemDetail> response =
                handler.handleIllegalState(new IllegalStateException("acme.api-key 未配置"), request("GET", "/api/acme/sign"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody().getDetail()).isEqualTo("acme.api-key 未配置");
    }

    @Test
    @DisplayName("未预期异常 → 500，且不把原始 message 回给调用方")
    void unexpectedBecomes500WithoutLeakingMessage() {
        ResponseEntity<ProblemDetail> response = handler.handleUnexpected(
                new NullPointerException("acme at https://internal.example.com key=demo-secret"),
                request("GET", "/api/acme/info"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody().getTitle()).isEqualTo("服务内部错误");
        assertThat(response.getBody().getDetail()).isEqualTo("服务内部错误");
        assertThat(response.getBody().toString()).doesNotContain("internal.example.com", "demo-secret");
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
                new HttpRequestMethodNotSupportedException("PUT", List.of("GET")),
                null, headers, HttpStatus.METHOD_NOT_ALLOWED, request("PUT", "/api/acme/info"));

        ProblemDetail detail = (ProblemDetail) response.getBody();
        assertThat(response.getHeaders().getAllow()).containsExactly(HttpMethod.GET);
        assertThat(detail.getDetail()).isEqualTo("该接口只支持 GET，收到 PUT");
        assertThat(detail.getTitle()).isEqualTo("请求方法不支持");
    }

    @Test
    @DisplayName("415 的 detail 说清收到了什么类型（这个模块有真 POST，415 是可达的）")
    void unsupportedMediaTypeExplainsReceivedType() {
        ResponseEntity<Object> response = handler.handleExceptionInternal(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON)),
                null, new HttpHeaders(), HttpStatus.UNSUPPORTED_MEDIA_TYPE, request("POST", "/api/acme/sign"));

        ProblemDetail detail = (ProblemDetail) response.getBody();
        assertThat(detail.getTitle()).isEqualTo("请求体类型不支持");
        assertThat(detail.getDetail()).isEqualTo("请求体只接受 application/json/application/*+json，收到 text/plain");
    }

    @Test
    @DisplayName("报文不可读 → 400，只给可执行提示，不回解析器原文")
    void unreadableBodyBecomes400WithoutParserNoise() {
        ResponseEntity<Object> response = handler.handleExceptionInternal(
                new HttpMessageNotReadableException("JSON parse error: Unexpected character ('o')",
                        new RuntimeException("stream read"), new MockHttpInputMessage(new byte[0])),
                null, new HttpHeaders(), HttpStatus.BAD_REQUEST, request("POST", "/api/acme/sign"));

        ProblemDetail detail = (ProblemDetail) response.getBody();
        assertThat(detail.getTitle()).isEqualTo("请求不合法");
        assertThat(detail.getDetail()).isEqualTo("请求体不是合法 JSON，请检查字段名与引号");
        assertThat(detail.getDetail()).doesNotContain("JSON parse error");
    }

    @Test
    @DisplayName("406 的 detail 列出服务端能产出的类型")
    void notAcceptableListsProducibleTypes() {
        ResponseEntity<Object> response = handler.handleExceptionInternal(
                new HttpMediaTypeNotAcceptableException(List.of(MediaType.APPLICATION_JSON)),
                null, new HttpHeaders(), HttpStatus.NOT_ACCEPTABLE, request("GET", "/api/acme/info"));

        ProblemDetail detail = (ProblemDetail) response.getBody();
        assertThat(detail.getTitle()).isEqualTo("响应类型不可接受");
        assertThat(detail.getDetail()).contains("application/json");
    }

    private static ServletWebRequest request(String method, String uri) {
        return new ServletWebRequest(new MockHttpServletRequest(method, uri));
    }
}