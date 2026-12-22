package org.asura.webflux.web;

import org.asura.webflux.config.WebfluxProperties;
import org.asura.webflux.service.ReadingStream;
import org.asura.webflux.service.RoomCatalog;
import org.asura.webflux.web.dto.SensorReadingResponse;
import org.asura.webflux.web.dto.StreamStatsResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.http.server.reactive.ServerHttpResponse;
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

    /**
     * SSE 推送。
     *
     * <p>{@code max} 用 {@code Integer} 接而不是 {@code int + defaultValue = "0"}：
     * 后者分不清"没传"和"传了 0"，于是 {@code ?max=0} 会悄悄按默认值推 10 条——
     * 客户端明确要 0 条，服务端给 10 条，这种"能跑但答非所问"最难在联调时发现。</p>
     */
    @GetMapping(value = "/rooms/{roomId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<SensorReadingResponse>> stream(
            @PathVariable String roomId,
            @RequestParam(required = false) Integer max,
            ServerHttpResponse response) {
        catalog.require(roomId);
        markAsUnbufferedStream(response);
        int limit = resolveLimit(max);
        markEffectiveLimit(response, limit);
        return stream.readings(roomId)
                .take(limit)
                .map(reading -> ServerSentEvent.builder(SensorReadingResponse.of(reading))
                        .id(Long.toString(reading.atEpochMilli()))
                        .event("reading")
                        .build());
    }

    @GetMapping("/stats")
    public StreamStatsResponse stats() {
        return new StreamStatsResponse(stream.activeSubscribers(), stream.totalSubscriptions(),
                stream.closedSubscriptions(), stream.droppedCount(), properties.bufferSize(),
                stream.producerAlive(), stream.productionFailures(), stream.publishFailures());
    }

    /**
     * 告诉调用方"这次实际会推几条"。
     *
     * <p>{@code ?max=999999} 被截到 100 时，客户端原来只能通过"数到 100 条流就断开"去反推，
     * 分不清是"推完了"还是"被截断了"。头里写明生效条数，配合 {@code take(n)}，
     * 客户端可以在收到 n 条后主动断开，不必等服务端关连接。</p>
     */
    private static void markEffectiveLimit(ServerHttpResponse response, int limit) {
        response.getHeaders().set("X-Max-Events", Integer.toString(limit));
    }

    /**
     * 告诉链路上的每一跳"别缓存、别攒"。
     *
     * <p>改前实测的响应头只有 {@code Content-Type: text/event-stream;charset=UTF-8} 与
     * {@code transfer-encoding: chunked}——{@code Cache-Control} 一个都没有。
     * SSE 的帧很小（几十字节），任何一层愿意攒就直接卡住：</p>
     * <ul>
     *   <li>中间的缓存/企业代理会按默认策略缓存 200 响应，客户端拿到的是一份旧流；</li>
     *   <li>Nginx 默认 {@code proxy_buffering on}，攒够 buffer 才往下发，
     *       表现为"连上了、几十秒没有一条数据，然后一次来一串"；
     *       响应头 {@code X-Accel-Buffering: no} 是它认的关闭开关（不必改 nginx.conf）。</li>
     * </ul>
     */
    private static void markAsUnbufferedStream(ServerHttpResponse response) {
        response.getHeaders().setCacheControl(CacheControl.noCache());
        response.getHeaders().set("X-Accel-Buffering", "no");
    }

    /** 没传 → 默认条数；传了就必须是正整数；超过上限按上限截断。 */
    int resolveLimit(Integer max) {
        if (max == null) {
            return properties.defaultMaxEvents();
        }
        if (max <= 0) {
            throw new IllegalArgumentException("max 必须是正整数，实际 " + max);
        }
        return Math.min(max, properties.maxEventsLimit());
    }
}
