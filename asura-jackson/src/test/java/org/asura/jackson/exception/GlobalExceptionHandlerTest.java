package org.asura.jackson.exception;

import org.asura.jackson.dto.ApiErrorResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 报文解析失败的对外文案。
 *
 * <p>这里测的不是"能返回 400"，而是**返回给调用方的那句话里不许有实现细节**：
 * 完全限定类名、字节偏移、`StreamReadFeature` 开关名、controller 方法签名都曾经原样漏出去过。
 * 另一半是兜底文案：根因没有 message、或 message 被清空之后，不能返回一个空字符串。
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