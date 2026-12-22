package org.asura.sse.web;

import org.asura.sse.service.SseBroadcaster;
import org.asura.sse.connection.ConnectionRegistry;
import org.asura.sse.connection.EventReplayBuffer;
import org.asura.sse.connection.SseHeartbeat;
import org.asura.sse.web.dto.DisconnectView;
import org.asura.sse.web.dto.SseStatsView;
import org.asura.sse.web.dto.SubscribeRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * SSE 入口。
 * <p>
 * {@code GET} 返回 {@link SseEmitter}，容器会把它当成流一直挂着，直到超时、客户端断开或服务端关闭。
 * 请求头里的 {@code Last-Event-ID} 由浏览器自动带上（不是我们自己定义的约定），值是上一个事件的 id。
 */
@RestController
@RequestMapping("/api/events")
public class SseController {

    private static final Logger log = LoggerFactory.getLogger(SseController.class);

    private final SseBroadcaster broadcaster;
    private final ConnectionRegistry registry;
    private final EventReplayBuffer replayBuffer;
    private final SseHeartbeat heartbeat;

    public SseController(SseBroadcaster broadcaster,
                         ConnectionRegistry registry,
                         EventReplayBuffer replayBuffer,
                         SseHeartbeat heartbeat) {
        this.broadcaster = broadcaster;
        this.registry = registry;
        this.replayBuffer = replayBuffer;
        this.heartbeat = heartbeat;
    }

    /**
     * 建立事件流。
     *
     * @param clientId    业务标识（用户 id、设备 id、订单页 id），同一 client 可开多条连接
     * @param channel     初始订阅的频道；不传则只收全局事件与点对点消息
     * @param lastEventId 断线重连时浏览器的 {@code Last-Event-ID}，服务端据此补发
     */
    @GetMapping(value = "/{clientId}", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter connect(@PathVariable String clientId,
                              @RequestParam(required = false) String channel,
                              @RequestHeader(value = "Last-Event-ID", required = false) Long lastEventId,
                              HttpServletResponse response) {
        log.info("收到 SSE 连接请求 clientId={} channel={} lastEventId={}", clientId, channel, lastEventId);
        // 响应头只有 Content-Type，没有 Cache-Control：中间缓存会按默认策略缓存 200，
        // Nginx 默认 proxy_buffering on 会攒够一批才下发。SSE 的帧只有几十字节，
        // 攒一次就是"连上了却长时间没有任何事件"。
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-cache");
        response.setHeader("X-Accel-Buffering", "no");
        return broadcaster.connect(clientId, channel, lastEventId);
    }

    @PostMapping("/{clientId}/subscribe")
    public ResponseEntity<Void> subscribe(@PathVariable String clientId,
                                          @Valid @RequestBody SubscribeRequest request) {
        broadcaster.subscribe(clientId, request.channel());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{clientId}/unsubscribe")
    public ResponseEntity<Void> unsubscribe(@PathVariable String clientId,
                                            @Valid @RequestBody SubscribeRequest request) {
        broadcaster.unsubscribe(clientId, request.channel());
        return ResponseEntity.noContent().build();
    }

    /**
     * 主动断开该客户端的全部连接。返回被断开的条数。
     */
    @DeleteMapping("/{clientId}")
    public ResponseEntity<DisconnectView> disconnect(@PathVariable String clientId) {
        return ResponseEntity.ok(new DisconnectView(clientId, broadcaster.disconnect(clientId)));
    }

    @GetMapping("/stats")
    public SseStatsView stats() {
        return new SseStatsView(
                registry.size(),
                registry.channelCount(),
                replayBuffer.currentSequence(),
                replayBuffer.size(),
                heartbeat.count(),
                registry.all().stream().map(connection -> connection.clientId()).distinct().count());
    }
}