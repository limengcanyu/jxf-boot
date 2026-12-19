package org.asura.redis.service;

import org.asura.test.container.AbstractRedisIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class IdempotencyIT extends AbstractRedisIntegrationTest {

    @Autowired
    private IdempotencyService idempotencyService;

    @Test
    @DisplayName("同一业务键只能抢占一次")
    void shouldAllowOnlyOneBegin() {
        String key = "order-" + UUID.randomUUID();

        assertThat(idempotencyService.tryBegin(key, Duration.ofMinutes(5))).isTrue();
        assertThat(idempotencyService.tryBegin(key, Duration.ofMinutes(5))).isFalse();
        assertThat(idempotencyService.isProcessing(key)).isTrue();
        assertThat(idempotencyService.completedResult(key)).isEmpty();
    }

    @Test
    @DisplayName("完成状态可被重放读取")
    void shouldReplayCompletedResult() {
        String key = "order-" + UUID.randomUUID();

        idempotencyService.tryBegin(key, Duration.ofMinutes(5));
        idempotencyService.markDone(key, "O-12345678", Duration.ofMinutes(5));

        assertThat(idempotencyService.isProcessing(key)).isFalse();
        assertThat(idempotencyService.completedResult(key)).contains("O-12345678");
        assertThat(idempotencyService.tryBegin(key, Duration.ofMinutes(5))).isFalse();
    }

    @Test
    @DisplayName("业务失败释放占位后允许重试")
    void shouldAllowRetryAfterRelease() {
        String key = "order-" + UUID.randomUUID();

        assertThat(idempotencyService.tryBegin(key, Duration.ofMinutes(5))).isTrue();
        idempotencyService.release(key);

        assertThat(idempotencyService.tryBegin(key, Duration.ofMinutes(5))).isTrue();
        assertThat(idempotencyService.completedResult(key)).isEqualTo(Optional.empty());
    }
}