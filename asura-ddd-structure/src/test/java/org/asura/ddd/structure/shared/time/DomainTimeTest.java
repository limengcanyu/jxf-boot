package org.asura.ddd.structure.shared.time;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 时间精度必须与库表一致。
 *
 * <p>改前实证：创建用户回 {@code "createdAt":"2026-12-21T10:10:47.126155Z"}（微秒），
 * 紧接着 {@code GET} 同一个用户回 {@code "2026-12-21T10:10:12Z"}（秒）——同一字段两种形状。
 * 根因是 {@code Instant.now()} 纳秒精度，而 MySQL 的 {@code TIMESTAMP} 默认只存到秒。
 */
class DomainTimeTest {

    @Test
    void nowIsTruncatedToMillis() {
        Instant now = DomainTime.now();

        assertThat(now).isEqualTo(now.truncatedTo(ChronoUnit.MILLIS));
        // 纳秒位被真正丢掉，不是"碰巧是 0"
        assertThat(now.getNano() % 1_000_000).isZero();
    }

    @Test
    void nowIsCloseToSystemClock() {
        Instant before = Instant.now();

        Instant now = DomainTime.now();

        assertThat(now).isBetween(before.minusSeconds(1), Instant.now().plusSeconds(1));
    }
}
