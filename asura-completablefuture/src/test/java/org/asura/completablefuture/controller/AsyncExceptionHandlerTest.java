package org.asura.completablefuture.controller;

import org.asura.completablefuture.dto.AsyncErrorResponse;
import org.asura.completablefuture.exception.AsyncTaskException;
import org.asura.completablefuture.exception.AsyncTimeoutException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 失败状态码：超时是 504（网关超时），下游报错是 502（上游坏了），都不能冒成 500。
 *
 * <p>另一半是"调用方自己写错了"：路径参数类型不对、路径不存在、动词不对，都必须是本模块的
 * {@code {code,message}} 信封，且要说是哪个参数、支持哪些方法；拿不到信息时写「未知」，不能写 null。
 */
class AsyncExceptionHandlerTest {

    private final AsyncExceptionHandler handler = new AsyncExceptionHandler();

    @Test
    @DisplayName("超时映射成 504，错误码可被调用方识别")
    void timeoutBecomesGatewayTimeout() {
        ResponseEntity<AsyncErrorResponse> response =
                handler.onTimeout(new AsyncTimeoutException("parallel 超时：PT2S", null));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.GATEWAY_TIMEOUT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo("ASYNC_TIMEOUT");
        assertThat(response.getBody().message()).contains("PT2S");
    }

    @Test
    @DisplayName("下游失败映射成 502，保留原始说明")
    void taskFailureBecomesBadGateway() {
        ResponseEntity<AsyncErrorResponse> response = handler.onTaskFailure(
                new AsyncTaskException("parallel 失败：库存服务不可用", new IllegalStateException("503")));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo("ASYNC_TASK_FAILED");
        assertThat(response.getBody().message()).contains("库存服务不可用");
    }

    @Test
    @DisplayName("路径参数类型不对：400 且点名参数、收到的值与期望类型")
    void typeMismatchNamesParameter() throws Exception {
        ResponseEntity<AsyncErrorResponse> response = handler.onTypeMismatch(mismatch("abc", Long.class, "id"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().code()).isEqualTo("BAD_REQUEST");
        assertThat(response.getBody().message()).isEqualTo("参数 id 需要 Long 类型，收到的是 abc");
    }

    @Test
    @DisplayName("超出 Long 范围的 id 走同一条出口，message 里带原样的数字串")
    void typeMismatchOnOverflow() throws Exception {
        ResponseEntity<AsyncErrorResponse> response =
                handler.onTypeMismatch(mismatch("99999999999999999999", Long.class, "id"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().message()).contains("99999999999999999999");
    }

    @Test
    @DisplayName("类型拿不到时写「未知」，不抛 NPE 也不写 null")
    void typeMismatchWithoutRequiredType() throws Exception {
        ResponseEntity<AsyncErrorResponse> response = handler.onTypeMismatch(mismatch("abc", null, "id"));

        assertThat(response.getBody().message()).isEqualTo("参数 id 需要 未知 类型，收到的是 abc");
    }

    @Test
    @DisplayName("404：错误码 NOT_FOUND，文案带出路径")
    void notFoundCarriesPath() {
        ResponseEntity<AsyncErrorResponse> response = handler.onNotFound(
                new NoResourceFoundException(HttpMethod.GET, "No static resource api/nope", "/api/nope"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody().code()).isEqualTo("NOT_FOUND");
        assertThat(response.getBody().message()).isEqualTo("资源不存在：/api/nope");
    }

    @Test
    @DisplayName("404：裸路径补斜杠，拿不到路径写「该路径」")
    void notFoundNormalisesPath() {
        assertThat(handler.onNotFound(new NoResourceFoundException(HttpMethod.GET, "No static resource", "api/nope"))
                .getBody().message()).isEqualTo("资源不存在：/api/nope");

        NoResourceFoundException broken = mock(NoResourceFoundException.class);
        assertThat(handler.onNotFound(broken).getBody().message()).isEqualTo("资源不存在：该路径");

        when(broken.getResourcePath()).thenReturn("  ");
        assertThat(handler.onNotFound(broken).getBody().message()).isEqualTo("资源不存在：该路径");
    }

    @Test
    @DisplayName("405：说清收到的方法与该路径支持的方法")
    void methodNotAllowedListsSupported() {
        ResponseEntity<AsyncErrorResponse> response = handler.onMethodNotSupported(
                new HttpRequestMethodNotSupportedException("POST", List.of("GET")));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(response.getBody().code()).isEqualTo("METHOD_NOT_ALLOWED");
        assertThat(response.getBody().message()).isEqualTo("请求方法不支持：POST，该路径支持：GET");
    }

    @Test
    @DisplayName("405：支持列表为 null 或空集合时写「未知」")
    void methodNotAllowedWithoutSupportedList() {
        HttpRequestMethodNotSupportedException noList = mock(HttpRequestMethodNotSupportedException.class);
        when(noList.getMethod()).thenReturn("PUT");

        // Mockito 对集合默认返回空集，必须显式给 null 才测得到「拿不到」那条分支
        when(noList.getSupportedHttpMethods()).thenReturn(null);
        assertThat(handler.onMethodNotSupported(noList).getBody().message())
                .isEqualTo("请求方法不支持：PUT，该路径支持：未知");

        when(noList.getSupportedHttpMethods()).thenReturn(java.util.Set.of());
        assertThat(handler.onMethodNotSupported(noList).getBody().message())
                .isEqualTo("请求方法不支持：PUT，该路径支持：未知");
    }

    @Test
    @DisplayName("415：说清收到的 Content-Type 与接受的类型")
    void mediaTypeNotSupportedNamesBothSides() {
        ResponseEntity<AsyncErrorResponse> response = handler.onMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON)));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertThat(response.getBody().code()).isEqualTo("UNSUPPORTED_MEDIA_TYPE");
        assertThat(response.getBody().message())
                .isEqualTo("Content-Type 不支持：text/plain，该路径支持：[application/json]");
    }

    @Test
    @DisplayName("415：单 String 构造器不带类型信息，写出 null 与「未知」而不是抛错")
    void mediaTypeNotSupportedWithNothingKnown() {
        assertThat(handler.onMediaTypeNotSupported(new HttpMediaTypeNotSupportedException("x"))
                .getBody().message()).isEqualTo("Content-Type 不支持：null，该路径支持：未知");
    }

    @Test
    @DisplayName("406：body 是字节数组，内容协商不会再失败")
    void notAcceptableAlwaysHasBody() {
        ResponseEntity<byte[]> response = handler.onNotAcceptable(
                new HttpMediaTypeNotAcceptableException(List.of(MediaType.TEXT_PLAIN)));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_ACCEPTABLE);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(new String(response.getBody(), StandardCharsets.UTF_8))
                .isEqualTo("{\"code\":\"NOT_ACCEPTABLE\",\"message\":\"Accept 无法满足：该路径只提供 [text/plain]\"}");
    }

    @Test
    @DisplayName("406：支持类型为空时写「未知」")
    void notAcceptableWithoutSupportedTypes() {
        assertThat(new String(handler.onNotAcceptable(new HttpMediaTypeNotAcceptableException("x")).getBody(),
                StandardCharsets.UTF_8))
                .isEqualTo("{\"code\":\"NOT_ACCEPTABLE\",\"message\":\"Accept 无法满足：该路径只提供 未知\"}");
    }

    /** 构造一条"路径参数转不过去"的异常，MethodParameter 指向真实的 controller 方法参数 */
    private MethodArgumentTypeMismatchException mismatch(String value, Class<?> requiredType, String name)
            throws Exception {
        MethodParameter parameter = new MethodParameter(
                AggregationController.class.getDeclaredMethod("detail", Long.class), 0);
        return new MethodArgumentTypeMismatchException(value, requiredType, name, parameter,
                new IllegalArgumentException("conversion failed"));
    }
}
