package org.asura.webflux.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RoomSummaryTest {

    private static final RoomProfile PROFILE = new RoomProfile("nj-1", "南阳一号机房", 28.0, 24.5, 30);

    @Test
    void liveKeepsMeasuredValueAndMarksSource() {
        RoomSummary summary = RoomSummary.live(PROFILE, 29.2, 3L);

        assertThat(summary.source()).isEqualTo("LIVE");
        assertThat(summary.celsius()).isEqualTo(29.2);
        assertThat(summary.overheating()).isTrue();
        assertThat(summary.alertCount()).isEqualTo(3L);
        assertThat(summary.degradedMode()).isFalse();
    }

    @Test
    void overheatingIsStrictlyAboveThreshold() {
        // 恰好等于阈值不算过热：改成 >= 会把"顶着阈值跑"的机房全部报成过热
        assertThat(RoomSummary.live(PROFILE, 28.0, 0L).overheating()).isFalse();
        assertThat(RoomSummary.live(PROFILE, 28.01, 0L).overheating()).isTrue();
    }

    @Test
    void degradedOverheatingFollowsBaselineAtThreshold() {
        // 基准温度恰好等于阈值：降级分支同样按「严格大于」判，不能因为降级就翻转
        RoomProfile atThreshold = new RoomProfile("nj-9", "临界机房", 27.0, 27.0, 30);

        assertThat(RoomSummary.degraded(atThreshold).overheating()).isFalse();
    }

    @Test
    void degradedFallsBackToBaselineAndNeverClaimsAlerts() {
        RoomSummary summary = RoomSummary.degraded(PROFILE);

        assertThat(summary.source()).isEqualTo("DEGRADED");
        assertThat(summary.celsius()).isEqualTo(24.5);
        assertThat(summary.overheating()).isFalse();
        assertThat(summary.alertCount()).isZero();
        assertThat(summary.degradedMode()).isTrue();
    }
}
