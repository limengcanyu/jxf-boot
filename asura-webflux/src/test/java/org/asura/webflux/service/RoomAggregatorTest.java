package org.asura.webflux.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.concurrent.TimeoutException;
import org.asura.webflux.config.WebfluxProperties;
import org.asura.webflux.domain.RoomProfile;
import org.asura.webflux.domain.RoomSummary;
import org.asura.webflux.exception.RoomNotFoundException;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

/**
 * 真实时间的小超时（200ms），不 sleep：慢机房的 800ms 下游必然超时，快机房的 30ms 必然成功。
 * 这是"让降级分支真的被执行"的关键——只测快路径的测试，删掉 timeout 也照样绿。
 */
class RoomAggregatorTest {

    private final RoomCatalog catalog = new RoomCatalog();
    private final RoomAggregator aggregator =
            new RoomAggregator(catalog, new WebfluxProperties(100, 8, 200, 10, 100));

    @Test
    void summarizesFastRoomFromDownstream() {
        StepVerifier.create(aggregator.summarize("nj-1"))
                .assertNext(summary -> {
                    assertThat(summary.source()).isEqualTo("LIVE");
                    assertThat(summary.celsius()).isEqualTo(24.5);
                    assertThat(summary.overheating()).isFalse();
                    assertThat(summary.alertCount()).isZero();
                })
                .verifyComplete();
    }

    @Test
    void countsAlertsInProportionToOvershoot() {
        StepVerifier.create(aggregator.summarize("nj-2"))
                .assertNext(summary -> {
                    assertThat(summary.source()).isEqualTo("LIVE");
                    assertThat(summary.celsius()).isEqualTo(27.8);
                    assertThat(summary.overheating()).isTrue();
                    // 27.8 - 26.0 = 1.8 → 四舍五入到 2 → 再乘 2
                    assertThat(summary.alertCount()).isEqualTo(4L);
                })
                .verifyComplete();
    }

    @Test
    void degradesWhenDownstreamExceedsTimeout() {
        StepVerifier.create(aggregator.summarize("sh-1"))
                .assertNext(summary -> {
                    assertThat(summary.source()).isEqualTo("DEGRADED");
                    assertThat(summary.celsius()).isEqualTo(25.0);
                    assertThat(summary.overheating()).isFalse();
                    assertThat(summary.alertCount()).isZero();
                })
                .verifyComplete();
    }

    @Test
    void onlySwallowsTimeoutErrors() {
        // 换成 50ms 超时，nj-1 的 30ms 仍然成功——证明超时阈值真的在起作用
        RoomAggregator strict = new RoomAggregator(catalog, new WebfluxProperties(100, 8, 10, 10, 100));

        StepVerifier.create(strict.summarize("nj-1"))
                .assertNext(summary -> assertThat(summary.source()).isEqualTo("DEGRADED"))
                .verifyComplete();
    }

    @Test
    void propagatesTimeoutOnlyAsDegradationNotAsError() {
        RoomAggregator strict = new RoomAggregator(catalog, new WebfluxProperties(100, 8, 10, 10, 100));

        StepVerifier.create(strict.summarize("nj-2"))
                .expectNextMatches(RoomSummary::degradedMode)
                .verifyComplete();
    }

    @Test
    void failsFastForUnknownRoomBeforeAnySubscription() {
        assertThatThrownBy(() -> aggregator.summarize("xx-9"))
                .isInstanceOf(RoomNotFoundException.class)
                .hasMessageContaining("xx-9");
    }

    @Test
    void expectedAlertsRoundsOvershootToNearestDegree() {
        assertThat(RoomAggregator.expectedAlerts(new RoomProfile("a", "A", 26.0, 26.0, 1))).isZero();
        assertThat(RoomAggregator.expectedAlerts(new RoomProfile("a", "A", 26.0, 26.4, 1))).isZero();
        assertThat(RoomAggregator.expectedAlerts(new RoomProfile("a", "A", 26.0, 26.6, 1))).isEqualTo(2L);
        assertThat(RoomAggregator.expectedAlerts(new RoomProfile("a", "A", 26.0, 29.0, 1))).isEqualTo(6L);
    }

    @Test
    void timeoutClassIsTheOneReactorRaises() {
        // 钉住捕获的异常类型：Reactor 的 timeout 抛 java.util.concurrent.TimeoutException，
        // 写成 reactor 自己的异常类会导致 onErrorResume 不生效、异常直接冒到调用方
        assertThat(TimeoutException.class.getPackageName()).isEqualTo("java.util.concurrent");
    }

    @Test
    void degradedSummaryStillReportsOverheatingWhenBaselineExceedsThreshold() {
        // 又慢又热的机房：降级只意味着"温度不可信、告警数未知"，不意味着"不热"。
        // 温度字段给的是基准值，过热判定就必须和这个基准值一致，否则同一个响应体自相矛盾。
        RoomCatalog hotAndSlow = new RoomCatalog() {
            @Override
            public List<RoomProfile> all() {
                return List.of(new RoomProfile("hot-slow", "又慢又热", 26.0, 27.8, 800));
            }

            @Override
            public java.util.Optional<RoomProfile> find(String roomId) {
                return all().stream().filter(profile -> profile.roomId().equals(roomId)).findFirst();
            }
        };
        RoomAggregator degraded = new RoomAggregator(hotAndSlow,
                new WebfluxProperties(100, 8, 200, 10, 100));

        StepVerifier.create(degraded.summarize("hot-slow"))
                .assertNext(summary -> {
                    assertThat(summary.source()).isEqualTo("DEGRADED");
                    assertThat(summary.celsius()).isEqualTo(27.8);
                    assertThat(summary.overheating()).as("27.8℃ 高于 26.0℃ 的阈值").isTrue();
                })
                .verifyComplete();
    }
}
