package org.asura.webflux.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.asura.webflux.config.WebfluxProperties;
import org.asura.webflux.domain.RoomProfile;
import org.asura.webflux.domain.SensorReading;
import org.asura.webflux.exception.RoomNotFoundException;
import org.asura.webflux.service.ReadingStream;
import org.asura.webflux.service.RoomCatalog;
import org.asura.webflux.web.dto.SensorReadingResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.mock.http.server.reactive.MockServerHttpResponse;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

/**
 * SSE 端点与 {@code max} 参数的上限逻辑。
 *
 * <p>{@code take(resolveLimit(max))} 是这个端点唯一"有逻辑"的一行：
 * 没有它，SSE 永不结束，{@code curl} 挂住、集成测试无法收尾；上限写错，
 * 客户端一个 {@code ?max=999999} 就能让服务端一直推。
 */
class StreamControllerTest {

    private static final RoomProfile NJ1 = new RoomProfile("nj-1", "南阳一号机房", 28.0, 24.5, 30);

    private final ReadingStream stream = mock(ReadingStream.class);
    private final RoomCatalog catalog = mock(RoomCatalog.class);
    private final WebfluxProperties properties = mock(WebfluxProperties.class);

    private StreamController controller;

    @BeforeEach
    void setUp() {
        when(properties.defaultMaxEvents()).thenReturn(10);
        when(properties.maxEventsLimit()).thenReturn(100);
        when(properties.bufferSize()).thenReturn(8);
        when(catalog.require("nj-1")).thenReturn(NJ1);
        when(stream.readings(anyString())).thenReturn(readings(500));
        controller = new StreamController(stream, catalog, properties);
    }

    @Test
    @DisplayName("SSE 帧带 id 与 event：id 用采样时间戳，客户端断线重连要靠它去重")
    void buildsServerSentEvents() {
        when(stream.readings("nj-1")).thenReturn(Flux.just(new SensorReading("nj-1", 24.8, false, 1700000000000L)));

        StepVerifier.create(controller.stream("nj-1", 5, new MockServerHttpResponse()))
                .assertNext(event -> {
                    assertThat(event.id()).isEqualTo("1700000000000");
                    assertThat(event.event()).isEqualTo("reading");
                    assertThat(event.data()).isEqualTo(
                            new SensorReadingResponse("nj-1", 24.8, false, 1700000000000L));
                })
                .verifyComplete();
    }

    @Test
    @DisplayName("不传 max 时取 defaultMaxEvents，而不是无限推")
    void appliesDefaultLimitWhenMaxAbsent() {
        StepVerifier.create(controller.stream("nj-1", null, new MockServerHttpResponse()))
                .expectNextCount(10)
                .verifyComplete();
    }

    @Test
    @DisplayName("显式传 max=0 是参数错误，不能悄悄按默认值推 10 条")
    void rejectsZeroMax() {
        assertThatThrownBy(() -> controller.resolveLimit(0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("正整数");
        assertThatThrownBy(() -> controller.stream("nj-1", 0, new MockServerHttpResponse()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("负数 max 同样拒掉，不当成\"未传\"")
    void rejectsNegativeMax() {
        assertThatThrownBy(() -> controller.resolveLimit(-7))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("-7");
    }

    @Test
    @DisplayName("max 超过上限时截到 maxEventsLimit：否则一个参数就能让服务端一直推")
    void capsLimitAtConfiguredMaximum() {
        MockServerHttpResponse response = new MockServerHttpResponse();

        StepVerifier.create(controller.stream("nj-1", 100_000, response))
                .expectNextCount(100)
                .verifyComplete();

        // 被截断了就要说，不能让客户端数到 100 条自己去猜是"推完了"还是"被砍了"
        assertThat(response.getHeaders().getFirst("X-Max-Events")).isEqualTo("100");
    }

    @Test
    @DisplayName("max 在上限内时按客户端要的数量取，头里写明生效条数")
    void honoursExplicitLimit() {
        MockServerHttpResponse response = new MockServerHttpResponse();

        StepVerifier.create(controller.stream("nj-1", 3, response))
                .expectNextCount(3)
                .verifyComplete();

        assertThat(response.getHeaders().getFirst("X-Max-Events")).isEqualTo("3");
    }

    @Test
    @DisplayName("不传 max 时头里也要写实际条数，客户端才知道默认给了多少")
    void reportsDefaultLimitInHeader() {
        MockServerHttpResponse response = new MockServerHttpResponse();

        StepVerifier.create(controller.stream("nj-1", null, response))
                .expectNextCount(10)
                .verifyComplete();

        assertThat(response.getHeaders().getFirst("X-Max-Events")).isEqualTo("10");
    }

    @Test
    @DisplayName("机房不存在在订阅前就拒掉，不会去开一条流")
    void rejectsUnknownRoomBeforeSubscribing() {
        when(catalog.require("xx-9")).thenThrow(new RoomNotFoundException("xx-9"));

        assertThatThrownBy(() -> controller.stream("xx-9", 5, new MockServerHttpResponse())).isInstanceOf(RoomNotFoundException.class);
        verify(stream, never()).readings("xx-9");
    }

    @Test
    @DisplayName("stats 把服务端计数与缓冲配置一起吐出来，降级可见")
    void reportsRuntimeStats() {
        when(stream.activeSubscribers()).thenReturn(2);
        when(stream.totalSubscriptions()).thenReturn(5L);
        when(stream.closedSubscriptions()).thenReturn(3L);
        when(stream.droppedCount()).thenReturn(7L);
        when(stream.producerAlive()).thenReturn(true);
        when(stream.productionFailures()).thenReturn(2L);
        when(stream.publishFailures()).thenReturn(4L);

        var stats = controller.stats();

        assertThat(stats.activeSubscribers()).isEqualTo(2);
        assertThat(stats.totalSubscriptions()).isEqualTo(5L);
        assertThat(stats.closedSubscriptions()).isEqualTo(3L);
        assertThat(stats.dropped()).isEqualTo(7L);
        assertThat(stats.bufferSize()).isEqualTo(8);
        // "服务活着但不再出数据"只能靠这两个字段看出来
        assertThat(stats.producerAlive()).isTrue();
        assertThat(stats.productionFailures()).isEqualTo(2L);
        assertThat(stats.publishFailures()).isEqualTo(4L);
    }

    private static Flux<SensorReading> readings(int count) {
        return Flux.range(0, count)
                .map(index -> new SensorReading("nj-1", 20.0 + index % 10, false, index + 1L));
    }

    @Test
    @DisplayName("SSE 响应头带 no-cache 与 X-Accel-Buffering: no（否则中间层会攒帧）")
    void marksResponseAsUnbufferedStream() {
        MockServerHttpResponse response = new MockServerHttpResponse();

        controller.stream("nj-1", 3, response).subscribe();

        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-cache");
        assertThat(response.getHeaders().getFirst("X-Accel-Buffering")).isEqualTo("no");
    }
}
