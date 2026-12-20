package org.asura.webflux.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import org.asura.webflux.config.WebfluxProperties;
import org.asura.webflux.domain.Diagnosis;
import org.asura.webflux.domain.RoomProfile;
import org.asura.webflux.domain.RoomSummary;
import org.asura.webflux.exception.RoomNotFoundException;
import org.asura.webflux.service.DiagnosisService;
import org.asura.webflux.service.RoomAggregator;
import org.asura.webflux.service.RoomCatalog;
import org.asura.webflux.web.dto.RoomSummaryResponse;
import org.asura.webflux.web.dto.RoomViewResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

/**
 * 机房接口的组装逻辑。
 *
 * <p>这里最值得钉的一条是 {@code degradedExpected}：它由"机房的下游耗时 vs 全局超时配置"
 * 算出来，是唯一一处把配置和机房数据放在一起比较的地方。这个字段错了，客户端会
 * 在 {@code source=LIVE} 时以为数据可信、在实际上已经降级时也以为可信。
 */
class RoomControllerTest {

    private static final RoomProfile NJ1 = new RoomProfile("nj-1", "南阳一号机房", 28.0, 24.5, 30);
    private static final RoomProfile SH1 = new RoomProfile("sh-1", "上海一号机房", 27.0, 25.0, 800);

    private final RoomCatalog catalog = mock(RoomCatalog.class);
    private final RoomAggregator aggregator = mock(RoomAggregator.class);
    private final DiagnosisService diagnosisService = mock(DiagnosisService.class);
    private final WebfluxProperties properties = mock(WebfluxProperties.class);

    private RoomController controller;

    @BeforeEach
    void setUp() {
        when(properties.downstreamTimeoutMillis()).thenReturn(200L);
        controller = new RoomController(catalog, aggregator, diagnosisService, properties);
    }

    @Test
    @DisplayName("列表页：按配置里的超时时间算出 degradedExpected，慢机房标 true")
    void marksSlowRoomsAsExpectedDegraded() {
        when(catalog.all()).thenReturn(List.of(NJ1, SH1));

        StepVerifier.create(controller.rooms())
                .assertNext(view -> {
                    assertThat(view.roomId()).isEqualTo("nj-1");
                    assertThat(view.degradedExpected()).isFalse();
                })
                .assertNext(view -> {
                    assertThat(view.roomId()).isEqualTo("sh-1");
                    assertThat(view.degradedExpected())
                            .as("800ms 的下游 vs 200ms 的超时，必须提前告知会降级")
                            .isTrue();
                })
                .verifyComplete();
    }

    @Test
    @DisplayName("超时配置超过 int 范围时不能溢出成负数——否则所有机房都被标成\"会降级\"")
    void doesNotOverflowWhenTimeoutExceedsIntRange() {
        // 实测：3_000_000_000ms 收窄成 int 是 -1294967296，30ms 的机房也会被判成"必然降级"，
        // 而 /summary 走的是 long，会老实返回 LIVE —— 两个接口互相打脸
        when(properties.downstreamTimeoutMillis()).thenReturn(3_000_000_000L);
        when(catalog.all()).thenReturn(List.of(NJ1, SH1));

        StepVerifier.create(controller.rooms())
                .assertNext(view -> assertThat(view.degradedExpected())
                        .as("30ms 的下游远快于超时，绝不能因为溢出被标成降级").isFalse())
                .assertNext(view -> assertThat(view.degradedExpected()).isFalse())
                .verifyComplete();
    }

    @Test
    @DisplayName("列表页：空目录返回空 Flux 而不是 null")
    void returnsEmptyFluxWhenCatalogEmpty() {
        when(catalog.all()).thenReturn(List.of());

        StepVerifier.create(controller.rooms()).verifyComplete();
    }

    @Test
    @DisplayName("单机房：编号不存在时在组装阶段就抛，不订阅也会失败")
    void failsForUnknownRoom() {
        when(catalog.require("xx-9")).thenThrow(new RoomNotFoundException("xx-9"));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> controller.room("xx-9"))
                .isInstanceOf(RoomNotFoundException.class);
    }

    @Test
    @DisplayName("单机房：详情字段来自配置表，不走聚合")
    void returnsRoomView() {
        when(catalog.require("nj-1")).thenReturn(NJ1);

        StepVerifier.create(controller.room("nj-1"))
                .assertNext(view -> assertThat(view)
                        .isEqualTo(new RoomViewResponse("nj-1", "南阳一号机房", 28.0, 24.5, 30, false)))
                .verifyComplete();
    }

    @Test
    @DisplayName("聚合：温度与告警来自 summary，名称来自配置表")
    void mergesSummaryWithProfileName() {
        when(aggregator.summarize("nj-2")).thenReturn(Mono.just(
                new RoomSummary("nj-2", 27.8, true, 4L, "LIVE")));
        when(catalog.require("nj-2")).thenReturn(new RoomProfile("nj-2", "南阳二号机房", 26.0, 27.8, 30));

        StepVerifier.create(controller.summary("nj-2"))
                .assertNext(response -> assertThat(response).isEqualTo(
                        new RoomSummaryResponse("nj-2", "南阳二号机房", 27.8, true, 4L, "LIVE")))
                .verifyComplete();
    }

    @Test
    @DisplayName("聚合：降级结果原样透出 source=DEGRADED，不能被包装成 LIVE")
    void keepsDegradedSource() {
        when(aggregator.summarize("sh-1")).thenReturn(Mono.just(
                new RoomSummary("sh-1", 25.0, false, 0L, "DEGRADED")));
        when(catalog.require("sh-1")).thenReturn(SH1);

        StepVerifier.create(controller.summary("sh-1"))
                .assertNext(response -> {
                    assertThat(response.source()).isEqualTo("DEGRADED");
                    assertThat(response.celsius()).isEqualTo(25.0);
                })
                .verifyComplete();
    }

    @Test
    @DisplayName("诊断：阻塞调用的结果原样映射，包含线程名这个关键证据")
    void mapsDiagnosis() {
        when(diagnosisService.inspect("nj-1"))
                .thenReturn(Mono.just(new Diagnosis("nj-1", "boundedElastic-1", 30, false)));

        StepVerifier.create(controller.diagnose("nj-1"))
                .assertNext(response -> {
                    assertThat(response.threadName()).isEqualTo("boundedElastic-1");
                    assertThat(response.onEventLoop()).isFalse();
                    assertThat(response.blockingMillis()).isEqualTo(30);
                })
                .verifyComplete();

        verify(diagnosisService).inspect("nj-1");
    }
}