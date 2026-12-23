package org.asura.netty.exception;

import java.util.List;

import org.asura.netty.dto.ApiErrorResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 失败信封的纯单元测试：不启容器，直接调 handler 看状态码与文案。
 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    @DisplayName("502/503/504：状态码照用异常里的，reason 必须出现在 message 里")
    void responseStatusKeepsReason() {
        assertThat(handler.handleStatus(new ResponseStatusException(HttpStatus.BAD_GATEWAY, "发送失败：Connection refused")))
                .satisfies(this::assertJson)
                .extracting(ResponseEntity::getStatusCode)
                .isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(handler.handleStatus(new ResponseStatusException(HttpStatus.BAD_GATEWAY, "发送失败：Connection refused")).getBody())
                .isEqualTo(new ApiErrorResponse("bad-gateway", "发送失败：Connection refused"));

        assertThat(handler.handleStatus(new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT, "3 秒内没有回包")).getBody())
                .isEqualTo(new ApiErrorResponse("gateway-timeout", "3 秒内没有回包"));

        assertThat(handler.handleStatus(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "发送被中断")).getBody())
                .isEqualTo(new ApiErrorResponse("service-unavailable", "发送被中断"));
    }

    @Test
    @DisplayName("reason 为空时不能返回 message=null，要给一句能读的兜底")
    void responseStatusWithoutReasonStillHasMessage() {
        ResponseEntity<ApiErrorResponse> response =
                handler.handleStatus(new ResponseStatusException(HttpStatus.CONFLICT));

        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().error()).isEqualTo("error-409");
        assertThat(response.getBody().message()).contains("请求失败");
    }

    @Test
    @DisplayName("404：路径补回前导斜杠")
    void notFound() {
        assertThat(handler.handleNotFound(new NoResourceFoundException(HttpMethod.GET, "/netty/nope", "netty/nope")).getBody())
                .isEqualTo(new ApiErrorResponse("not-found", "资源不存在：/netty/nope"));
    }

    @Test
    @DisplayName("405：点名收到的方法并列出支持哪些")
    void methodNotAllowed() {
        ResponseEntity<ApiErrorResponse> response = handler.handleMethod(
                new HttpRequestMethodNotSupportedException("POST", List.of("GET")));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(response.getBody().error()).isEqualTo("method-not-allowed");
        assertThat(response.getBody().message()).contains("POST").contains("GET");
    }

    @Test
    @DisplayName("404/405 的边界：路径为 null、支持方法列表为空时也要给出可读文案")
    void frameworkErrorsWithoutDetails() {
        assertThat(handler.handleNotFound(new NoResourceFoundException(HttpMethod.GET, "/x", null)).getBody().message())
                .isEqualTo("资源不存在：/");
        assertThat(handler.handleMethod(new HttpRequestMethodNotSupportedException("POST")).getBody().message())
                .contains("未知");
        assertThat(handler.handleMediaType(new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of())).getBody())
                .isNotNull();
    }

    @Test
    @DisplayName("415 / 400：同一套信封")
    void mediaTypeAndUnreadable() {
        assertThat(handler.handleMediaType(new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON)))
                .getBody().error()).isEqualTo("unsupported-media-type");
        assertThat(handler.handleNotReadable(new HttpMessageNotReadableException("bad json", null)).getBody())
                .isEqualTo(new ApiErrorResponse("bad-request", "请求体不是合法的 JSON 或字段类型不匹配"));
    }

    @Test
    @DisplayName("406 回的是字节数组：协商已失败，转发对象会得到空响应")
    void notAcceptableReturnsBytes() {
        ResponseEntity<byte[]> response = handler.handleNotAcceptable(new HttpMediaTypeNotAcceptableException(List.of(MediaType.TEXT_PLAIN)));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_ACCEPTABLE);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(new String(response.getBody(), java.nio.charset.StandardCharsets.UTF_8))
                .contains("not-acceptable");
    }

    @Test
    @DisplayName("其余异常兜底 500，不回堆栈细节")
    void unexpected() {
        assertThat(handler.handleOther(new IllegalStateException("boom")).getBody())
                .isEqualTo(new ApiErrorResponse("internal-error", "服务器内部错误"));
    }

    private void assertJson(ResponseEntity<ApiErrorResponse> response) {
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
    }
}
