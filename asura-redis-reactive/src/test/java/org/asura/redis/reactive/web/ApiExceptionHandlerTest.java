package org.asura.redis.reactive.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.asura.redis.reactive.exception.SessionNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.serializer.SerializationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

/**
 * 异常处理器与 DTO 映射的单测。
 *
 * <p>异常处理器用的是 RFC 7807 的 `ProblemDetail`：状态码在 `status`、错误码在自定义属性 `code`。
 * 调用方（前端或网关）实际依赖的是 `code`，不是文案，所以这里断言的是 `code` 而不是中文标题。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    @DisplayName("会话不存在 → 404 + SESSION_NOT_FOUND，detail 里带 userId")
    void mapsSessionNotFoundTo404() {
        ProblemDetail detail = handler.onSessionNotFound(new SessionNotFoundException("u404"));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(detail.getProperties()).containsEntry("code", "SESSION_NOT_FOUND");
        assertThat(detail.getDetail()).contains("u404");
        assertThat(detail.getTitle()).isEqualTo("会话不存在");
    }

    @Test
    @DisplayName("参数不合法 → 400 + INVALID_ARGUMENT，原因原样带上")
    void mapsIllegalArgumentTo400() {
        ProblemDetail detail = handler.onInvalidArgument(new IllegalArgumentException("ranking-size 必须为正数"));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(detail.getProperties()).containsEntry("code", "INVALID_ARGUMENT");
        assertThat(detail.getDetail()).contains("ranking-size");
    }

    @Test
    @DisplayName("Redis 值读不出来 → 500 + DATA_UNREADABLE，不能混成 400 让人去改请求参数")
    void mapsUnreadableValueTo500WithCode() {
        ProblemDetail detail = handler.onUnreadableRedisValue(
                new SerializationException("Could not read JSON", new IllegalStateException("bad token")));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.value());
        assertThat(detail.getProperties()).containsEntry("code", "DATA_UNREADABLE");
        assertThat(detail.getDetail()).contains("bad token");
    }
}
