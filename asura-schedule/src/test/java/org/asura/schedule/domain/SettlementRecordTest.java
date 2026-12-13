package org.asura.schedule.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 结算单的状态迁移与重试上限。这两条是批处理的"刹车"，错了就是无限重试或过早放弃。
 */
class SettlementRecordTest {

    private static SettlementRecord pending() {
        return new SettlementRecord("S-1", "ORD-1001", new BigDecimal("12.30"),
                SettlementStatus.PENDING, 0, null, Instant.now());
    }

    @Test
    @DisplayName("金额必须为正数：null、0、负数都拒绝")
    void rejectsNonPositiveAmount() {
        assertThatThrownBy(() -> new SettlementRecord("S-1", "ORD-1", null,
                SettlementStatus.PENDING, 0, null, Instant.now()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("必须为正数");
        assertThatThrownBy(() -> new SettlementRecord("S-1", "ORD-1", BigDecimal.ZERO,
                SettlementStatus.PENDING, 0, null, Instant.now()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SettlementRecord("S-1", "ORD-1", new BigDecimal("-1"),
                SettlementStatus.PENDING, 0, null, Instant.now()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("done() 置 DONE、清空错误、刷新时间")
    void doneMarksRecordSettled() {
        SettlementRecord failed = new SettlementRecord("S-1", "ORD-1001", new BigDecimal("1.00"),
                SettlementStatus.FAILED, 2, "对账不平", Instant.EPOCH);

        SettlementRecord done = failed.done();

        assertThat(done.status()).isEqualTo(SettlementStatus.DONE);
        assertThat(done.attempts()).isEqualTo(2).as("已尝试次数不清零，历史要留");
        assertThat(done.lastError()).isNull();
        assertThat(done.settled()).isTrue();
        assertThat(done.updatedAt()).isAfter(Instant.EPOCH);
    }

    @Test
    @DisplayName("failed() 未达上限是 FAILED，达到上限才是 DEAD")
    void failedMovesToDeadAtThreshold() {
        SettlementRecord once = pending().failed("通道拒绝", 3);
        assertThat(once.status()).isEqualTo(SettlementStatus.FAILED);
        assertThat(once.attempts()).isEqualTo(1);
        assertThat(once.lastError()).isEqualTo("通道拒绝");
        assertThat(once.settled()).isFalse();

        SettlementRecord twice = once.failed("通道拒绝", 3);
        assertThat(twice.status()).isEqualTo(SettlementStatus.FAILED);

        SettlementRecord third = twice.failed("通道拒绝", 3);
        assertThat(third.status()).isEqualTo(SettlementStatus.DEAD);
        assertThat(third.attempts()).isEqualTo(3);
    }

    @Test
    @DisplayName("原对象不可变：状态迁移返回新实例")
    void originalInstanceIsImmutable() {
        SettlementRecord record = pending();
        record.failed("x", 1);
        assertThat(record.status()).isEqualTo(SettlementStatus.PENDING);
        assertThat(record.attempts()).isZero();
    }
}