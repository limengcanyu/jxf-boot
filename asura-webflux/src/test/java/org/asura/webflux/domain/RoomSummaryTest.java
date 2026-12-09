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
    void degradedFallsBackToBaselineAndNeverClaimsAlerts() {
        RoomSummary summary = RoomSummary.degraded(PROFILE);

        assertThat(summary.source()).isEqualTo("DEGRADED");
        assertThat(summary.celsius()).isEqualTo(24.5);
        assertThat(summary.overheating()).isFalse();
        assertThat(summary.alertCount()).isZero();
        assertThat(summary.degradedMode()).isTrue();
    }
}
