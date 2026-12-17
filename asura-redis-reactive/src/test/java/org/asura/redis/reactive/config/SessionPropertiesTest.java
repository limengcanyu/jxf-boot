package org.asura.redis.reactive.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class SessionPropertiesTest {

    @Test
    void keepsConfiguredValues() {
        SessionProperties properties = new SessionProperties("asura", Duration.ofMinutes(30), 100);

        assertThat(properties.normalizedPrefix()).isEqualTo("asura");
        assertThat(properties.sessionTtl()).isEqualTo(Duration.ofMinutes(30));
        assertThat(properties.rankingSize()).isEqualTo(100);
    }

    @Test
    void stripsColonsFromPrefix() {
        assertThat(new SessionProperties(":asura:", Duration.ofMinutes(1), 10).normalizedPrefix())
                .isEqualTo("asura");
    }

    @Test
    void rejectsPrefixThatBecomesBlank() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SessionProperties(" : ", Duration.ofMinutes(1), 10).normalizedPrefix())
                .withMessageContaining("规范化后为空");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SessionProperties("::", Duration.ofMinutes(1), 10).normalizedPrefix())
                .withMessageContaining("规范化后为空");
    }

    @Test
    void rejectsBlankPrefixAtConstruction() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SessionProperties(" ", Duration.ofMinutes(1), 10))
                .withMessageContaining("key-prefix 不能为空");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SessionProperties(null, Duration.ofMinutes(1), 10))
                .withMessageContaining("key-prefix 不能为空");
    }

    @Test
    void rejectsNullTtl() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SessionProperties("asura", null, 10))
                .withMessageContaining("session-ttl");
    }

    @Test
    void rejectsSubMillisecondTtl() {
        // 正值但不足 1 毫秒：toMillis() 截断成 0，落到 Redis 就是 PEXPIRE key 0
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SessionProperties("asura", Duration.ofNanos(500_000), 10))
                .withMessageContaining("session-ttl");
        // 边界：1 毫秒要放行
        assertThat(new SessionProperties("asura", Duration.ofMillis(1), 10).sessionTtl())
                .isEqualTo(Duration.ofMillis(1));
    }

    @Test
    void rejectsPrefixWithWhitespaceInside() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SessionProperties("asura staging", Duration.ofMinutes(1), 10).normalizedPrefix())
                .withMessageContaining("不能含空白");
    }

    @Test
    void rejectsNegativeTtl() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SessionProperties("asura", Duration.ofSeconds(-1), 10))
                .withMessageContaining("至少 1 毫秒");
    }

    @Test
    void rejectsNonPositiveTtlAndSize() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SessionProperties("asura", Duration.ZERO, 10));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SessionProperties("asura", Duration.ofMinutes(1), 0));
    }
}
