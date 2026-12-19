package org.asura.webflux.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.asura.webflux.exception.RoomNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.server.ServerWebInputException;

/**
 * 错误体是 RFC 9457 结构，客户端靠 {@code status} 与 {@code code} 分支。
 *
 * <p>两条断言缺一不可：{@code status} 决定 HTTP 状态码，{@code code} 是给程序判断的稳定标识。
 * 只断言标题的话，把 404 写成 400 也照样绿。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    @DisplayName("机房不存在 → 404 + ROOM_NOT_FOUND，消息里带编号")
    void mapsRoomNotFound() {
        ProblemDetail detail = handler.onRoomNotFound(new RoomNotFoundException("xx-9"));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(detail.getTitle()).isEqualTo("机房不存在");
        assertThat(detail.getDetail()).contains("xx-9");
        assertThat(detail.getProperties()).containsEntry("code", "ROOM_NOT_FOUND");
    }

    @Test
    @DisplayName("参数不合法 → 400 + INVALID_ARGUMENT，且把原因带回给调用方")
    void mapsInvalidArgument() {
        ProblemDetail detail = handler.onInvalidArgument(new IllegalArgumentException("温度超出合理范围: 300.0"));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(detail.getTitle()).isEqualTo("请求参数不合法");
        assertThat(detail.getDetail()).contains("温度超出合理范围");
        assertThat(detail.getProperties()).containsEntry("code", "INVALID_ARGUMENT");
    }

    @Test
    @DisplayName("参数解析失败（?max=abc）→ 400 + INVALID_ARGUMENT，而不是没有 code 的默认体")
    void mapsUnreadableInput() {
        ServerWebInputException error = new ServerWebInputException("Failed to read HTTP message");

        ProblemDetail detail = handler.onUnreadableInput(error);

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(detail.getProperties()).containsEntry("code", "INVALID_ARGUMENT");
        // 原始异常消息不外泄给调用方
        assertThat(detail.getDetail()).doesNotContain("Failed to read HTTP message");
    }

    @Test
    @DisplayName("两个错误码不同：客户端不能靠 status 区分两类失败之外的东西")
    void usesDistinctCodes() {
        String notFound = (String) handler.onRoomNotFound(new RoomNotFoundException("a")).getProperties().get("code");
        String invalid = (String) handler.onInvalidArgument(new IllegalArgumentException("b")).getProperties().get("code");

        assertThat(notFound).isNotEqualTo(invalid);
    }
}