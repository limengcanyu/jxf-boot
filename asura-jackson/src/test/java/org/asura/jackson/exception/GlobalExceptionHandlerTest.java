package org.asura.jackson.exception;

import org.asura.jackson.dto.ApiErrorResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 报文解析失败的对外文案。
 *
 * <p>这里测的不是"能返回 400"，而是**返回给调用方的那句话里不许有实现细节**：
 * 完全限定类名、字节偏移、`StreamReadFeature` 开关名、controller 方法签名都曾经原样漏出去过。
 * 另一半是兜底文案：根因没有 message、或 message 被清空之后，不能返回一个空字符串。
 *
 * <p>404/405/406/415 这四条单测钉的是"形状与 400 一致"：错误码是 {@code not-found} 这类稳定的判别值，
 * 不是 Spring 默认响应里的 {@code error:"Not Found"} 英文短语；文案里得有调用方能用的信息
 * （哪个路径、支持哪些方法），但拿不到信息时不能拼出 {@code null}。
 * 真端口打不出来 405/406/415 的一部分分支（没有请求体、只产出 JSON 时协商不会失败），所以单测是唯一保障。
 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    @DisplayName("剥掉 at [Source: ...] 的位置信息，只留原因")
    void stripsSourceLocation() {
        ApiErrorResponse body = handle(payload(
                "Cannot deserialize value of type `java.time.LocalDate` from String \"2026-13-45\""
                        + " at [Source: (byte[])\"{\\\"localDate\\\":\\\"2026-13-45\\\"}\"; line: 1, column: 46]"));

        assertThat(body.error()).isEqualTo("bad-request");
        assertThat(body.message())
                .contains("Cannot deserialize value of type")
                .doesNotContain("at [Source:")
                .doesNotContain("line: 1")
                .doesNotContain("column:");
    }

    @Test
    @DisplayName("Jackson 把根因包在 (error: ...) 里时只留内层原因")
    void unwrapsNestedError() {
        ApiErrorResponse body = handle(payload(
                "JSON parse error: Unexpected character (error: 期望的字段名不合法)"));

        assertThat(body.message()).isEqualTo("期望的字段名不合法");
    }

    @Test
    @DisplayName("根因没有 message 时给兜底文案，不返回空字符串")
    void fallsBackWhenMessageIsNull() {
        ApiErrorResponse body = handle(payload(null));

        assertThat(body.message()).isEqualTo("请求体不能为空或格式不合法");
    }

    @Test
    @DisplayName("根因 message 全是空白时同样兜底")
    void fallsBackWhenMessageIsBlank() {
        ApiErrorResponse body = handle(payload("   "));

        assertThat(body.message()).isEqualTo("请求体不能为空或格式不合法");
    }

    @Test
    @DisplayName("清掉位置信息后什么都不剩时，给「报文格式不合法」而不是空串")
    void fallsBackWhenEverythingIsStripped() {
        ApiErrorResponse body = handle(payload(" at [Source: (byte[])\"x\"; line: 1, column: 1]"));

        assertThat(body.message()).isEqualTo("报文格式不合法");
    }

    @Test
    @DisplayName("请求体缺失单独给一句话，不把 controller 方法签名带出去")
    void missingBodyHasItsOwnMessage() {
        ApiErrorResponse body = handle(payload(
                "Required request body is missing: public org.asura.jackson.dto.Person "
                        + "org.asura.jackson.controller.JacksonDemoController.echoPerson(org.asura.jackson.dto.Person)"));

        assertThat(body.message()).isEqualTo("请求体不能为空");
    }

    @Test
    @DisplayName("状态码固定 400")
    void alwaysBadRequest() {
        ResponseEntity<ApiErrorResponse> response = handler.handleNotReadable(
                new HttpMessageNotReadableException("x", new IllegalArgumentException("boom"), new MockHttpInputMessage("{}".getBytes(StandardCharsets.UTF_8))));

        assertThat(response.getStatusCode().value()).isEqualTo(400);
    }

    @Test
    @DisplayName("404：错误码固定 not-found，文案带出路径")
    void notFoundCarriesPath() {
        ResponseEntity<ApiErrorResponse> response = handler.handleNotFound(
                new NoResourceFoundException(HttpMethod.GET, "No static resource api/jackson/nope", "/api/jackson/nope"));

        assertThat(response.getStatusCode().value()).isEqualTo(404);
        assertThat(response.getBody().error()).isEqualTo("not-found");
        // 已带前导斜杠时不能再补一个，否则会变成 //api/jackson/nope（这条断言是实际跑出来的）
        assertThat(response.getBody().message()).isEqualTo("资源不存在：/api/jackson/nope");
    }

    @Test
    @DisplayName("404：裸路径（不带前导斜杠）补一个斜杠再输出")
    void notFoundWithoutLeadingSlash() {
        ResponseEntity<ApiErrorResponse> response = handler.handleNotFound(
                new NoResourceFoundException(HttpMethod.GET, "No static resource", "api/jackson/nope"));

        assertThat(response.getBody().message()).isEqualTo("资源不存在：/api/jackson/nope");
    }

    @Test
    @DisplayName("404：拿不到路径时给「该路径」，不拼出 null")
    void notFoundWithoutPath() {
        NoResourceFoundException broken = mock(NoResourceFoundException.class);
        when(broken.getResourcePath()).thenReturn(null);

        assertThat(handler.handleNotFound(broken).getBody().message()).isEqualTo("资源不存在：该路径");

        when(broken.getResourcePath()).thenReturn("  ");
        assertThat(handler.handleNotFound(broken).getBody().message()).isEqualTo("资源不存在：该路径");
    }

    @Test
    @DisplayName("405：说清请求方法与该路径支持的方法")
    void methodNotAllowedListsSupported() {
        ResponseEntity<ApiErrorResponse> response = handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("DELETE", List.of("GET", "POST")));

        assertThat(response.getStatusCode().value()).isEqualTo(405);
        assertThat(response.getBody().error()).isEqualTo("method-not-allowed");
        assertThat(response.getBody().message()).isEqualTo("请求方法不支持：DELETE，该路径支持：GET, POST");
    }

    @Test
    @DisplayName("405：支持列表拿不到时给「未知」，不抛 NPE 也不写 null")
    void methodNotAllowedWithoutSupportedList() {
        HttpRequestMethodNotSupportedException noList = mock(HttpRequestMethodNotSupportedException.class);
        when(noList.getMethod()).thenReturn("PUT");

        // 必须显式给 null：Mockito 默认对集合返回空集，不给就测不到「拿不到列表」这条分支
        when(noList.getSupportedHttpMethods()).thenReturn(null);
        assertThat(handler.handleMethodNotSupported(noList).getBody().message())
                .isEqualTo("请求方法不支持：PUT，该路径支持：未知");

        when(noList.getSupportedHttpMethods()).thenReturn(java.util.Set.of());
        assertThat(handler.handleMethodNotSupported(noList).getBody().message())
                .isEqualTo("请求方法不支持：PUT，该路径支持：未知");
    }

    @Test
    @DisplayName("415：说清收到的 Content-Type 与该路径接受的类型")
    void unsupportedMediaTypeNamesBothSides() {
        ResponseEntity<ApiErrorResponse> response = handler.handleMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON)));

        assertThat(response.getStatusCode().value()).isEqualTo(415);
        assertThat(response.getBody().error()).isEqualTo("unsupported-media-type");
        assertThat(response.getBody().message()).isEqualTo(
                "Content-Type 不支持：text/plain，该路径支持：[application/json]");
    }

    @Test
    @DisplayName("415：单 String 构造器不带 Content-Type、也不带支持列表，不能写出 null")
    void unsupportedMediaTypeWithNothingKnown() {
        String message = handler.handleMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException("不支持的媒体类型")).getBody().message();

        assertThat(message).isEqualTo("Content-Type 不支持：null，该路径支持：未知");
    }

    @Test
    @DisplayName("406：body 是字节数组，内容协商不会再失败（不再是空响应）")
    void notAcceptableAlwaysHasBody() {
        ResponseEntity<byte[]> response = handler.handleNotAcceptable(
                new HttpMediaTypeNotAcceptableException(List.of(MediaType.TEXT_PLAIN)));

        assertThat(response.getStatusCode().value()).isEqualTo(406);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(new String(response.getBody(), StandardCharsets.UTF_8))
                .isEqualTo("{\"error\":\"not-acceptable\",\"message\":\"Accept 无法满足：该路径只提供 [text/plain]\"}");
    }

    @Test
    @DisplayName("406：支持类型为空时写「未知」")
    void notAcceptableWithoutSupportedTypes() {
        String body = new String(handler.handleNotAcceptable(
                new HttpMediaTypeNotAcceptableException("x")).getBody(), StandardCharsets.UTF_8);

        assertThat(body).isEqualTo("{\"error\":\"not-acceptable\",\"message\":\"Accept 无法满足：该路径只提供 未知\"}");
    }

    private ApiErrorResponse handle(HttpMessageNotReadableException exception) {
        return handler.handleNotReadable(exception).getBody();
    }

    /** 构造一个"根因带着这段 message"的异常，模拟 Jackson 抛出来的形态。 */
    private HttpMessageNotReadableException payload(String causeMessage) {
        Throwable cause = new IllegalArgumentException(causeMessage);
        return new HttpMessageNotReadableException("JSON parse error", cause,
                new MockHttpInputMessage("{}".getBytes(StandardCharsets.UTF_8)));
    }

}