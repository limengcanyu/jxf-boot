package org.asura.schedule.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * retryable 的边界：DONE / DEAD 永不再试，attempts 达到上限也不再试。
 */
class SettlementStatusTest {

    @Test
    @DisplayName("PENDING 与 FAILED 在未达上限时可重试")
    void pendingAndFailedAreRetryableBelowLimit() {
        assertThat(SettlementStatus.PENDING.retryable(3, 0)).isTrue();
        assertThat(SettlementStatus.FAILED.retryable(3, 2)).isTrue();
    }

    @Test
    @DisplayName("达到上限后连 PENDING 也不捞：上限是硬边界")
    void stopsAtMaxRetry() {
        assertThat(SettlementStatus.PENDING.retryable(3, 3)).isFalse();
        assertThat(SettlementStatus.FAILED.retryable(3, 4)).isFalse();
    }

    @Test
    @DisplayName("DONE 与 DEAD 无论 attempts 多少都不再重试")
    void terminalStatusesNeverRetry() {
        assertThat(SettlementStatus.DONE.retryable(3, 0)).isFalse();
        assertThat(SettlementStatus.DEAD.retryable(99, 0)).isFalse();
    }
}