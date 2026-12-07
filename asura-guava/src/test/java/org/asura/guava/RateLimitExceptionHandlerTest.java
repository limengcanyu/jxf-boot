package org.asura.guava;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 限流拒绝必须是 429 + Retry-After，而不是 500。
 */
class RateLimitExceptionHandlerTest {

    private final RateLimitExceptionHandler handler = new RateLimitExceptionHandler();

    @Test
    @DisplayName("限流异常转成 429，并带上 Retry-After 与原始提示")
    void mapsToTooManyRequests() {
        ResponseEntity<Map<String, Object>> response =
                handler.handle(new RateLimitExceededException("当前排队人数较多"));

        assertThat(response.getStatusCode().value()).isEqualTo(429);
        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("1");
        assertThat(response.getBody())
                .containsEntry("code", 429)
                .containsEntry("message", "当前排队人数较多");
    }
}
