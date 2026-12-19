package org.asura.webflux.web;

import org.asura.webflux.config.WebfluxProperties;
import org.asura.webflux.service.ReadingStream;
import org.asura.webflux.service.RoomCatalog;
import org.asura.webflux.web.dto.SensorReadingResponse;
import org.asura.webflux.web.dto.StreamStatsResponse;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

/**
 * SSE 推送与运行时统计。
 *
 * <p>返回 {@code Flux<ServerSentEvent<...>>} 就是全部：Spring 会把每条元素写成一个
 * {@code event:} 帧，中间不需要循环、不需要 flush、不需要 {@code SseEmitter} 手管生命周期。
 * 客户端断开时框架自动取消订阅，下游 {@code doOnCancel} 立刻被触发。</p>
 *
 * <p>{@code take(limit)} 是必须的：无限流会让 {@code curl} 永远不返回，
 * 也让集成测试没法结束。真实项目里通常靠客户端断开取消，这里给个上限方便演示。</p>
 */
@RestController
@RequestMapping("/api")
public class StreamController {

    private final ReadingStream stream;
    private final RoomCatalog catalog;
    private final WebfluxProperties properties;

    public StreamController(ReadingStream stream, RoomCatalog catalog, WebfluxProperties properties) {
        this.stream = stream;
        this.catalog = catalog;
        this.properties = properties;
    }

    @GetMapping(value = "/rooms/{roomId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<SensorReadingResponse>> stream(
            @PathVariable String roomId,
            @RequestParam(defaultValue = "0") int max) {
        catalog.require(roomId);
        return stream.readings(roomId)
                .take(resolveLimit(max))
                .map(reading -> ServerSentEvent.builder(SensorReadingResponse.of(reading))
                        .id(Long.toString(reading.atEpochMilli()))
                        .event("reading")
                        .build());
    }

    @GetMapping("/stats")
    public StreamStatsResponse stats() {
        return new StreamStatsResponse(stream.activeSubscribers(), stream.totalSubscriptions(),
                stream.closedSubscriptions(), stream.droppedCount(), properties.bufferSize(),
                stream.producerAlive(), stream.productionFailures());
    }

    private int resolveLimit(int max) {
        if (max <= 0) {
            return properties.defaultMaxEvents();
        }
        return Math.min(max, properties.maxEventsLimit());
    }
}
