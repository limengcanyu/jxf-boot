package org.asura.sse.web;

import org.asura.sse.connection.ClientConnection;
import org.asura.sse.connection.ConnectionRegistry;
import org.asura.sse.connection.EventReplayBuffer;
import org.asura.sse.connection.SseHeartbeat;
import org.asura.sse.config.SseProperties;
import org.asura.sse.service.SseBroadcaster;
import org.asura.sse.web.dto.DisconnectView;
import org.asura.sse.web.dto.SseStatsView;
import org.asura.sse.web.dto.SubscribeRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * SSE 控制器：薄壳，但参数名与状态码是前端契约。
 */
class SseControllerTest {

    private static final SseProperties PROPERTIES =
            new SseProperties(Duration.ofMinutes(5), Duration.ofSeconds(15), 10, List.of("*"));

    private final SseBroadcaster broadcaster = mock(SseBroadcaster.class);
    private final SseHeartbeat heartbeat = mock(SseHeartbeat.class);
    private final ConnectionRegistry registry = new ConnectionRegistry();
    private final EventReplayBuffer replayBuffer = new EventReplayBuffer(PROPERTIES);
    private final SseController controller = new SseController(broadcaster, registry, replayBuffer, heartbeat);

    @Test
    @DisplayName("建流：把 clientId、channel、Last-Event-ID 原样交给广播器，返回它给的 emitter")
    void connectDelegatesToBroadcaster() {
        SseEmitter emitter = new SseEmitter();
        when(broadcaster.connect("c1", "orders", 5L)).thenReturn(emitter);

        SseEmitter returned = controller.connect("c1", "orders", 5L, new MockHttpServletResponse());

        assertThat(returned).isSameAs(emitter);
        verify(broadcaster).connect("c1", "orders", 5L);
    }

    @Test
    @DisplayName("建流时告诉链路上的缓存与 Nginx 不要攒：no-cache + X-Accel-Buffering: no")
    void connectMarksResponseAsUnbufferedStream() {
        when(broadcaster.connect("c1", "orders", null)).thenReturn(new SseEmitter());
        MockHttpServletResponse response = new MockHttpServletResponse();

        controller.connect("c1", "orders", null, response);

        assertThat(response.getHeader("Cache-Control")).isEqualTo("no-cache");
        assertThat(response.getHeader("X-Accel-Buffering")).isEqualTo("no");
    }

    @Test
    @DisplayName("订阅与退订返回 204（没有响应体，前端只关心成功与否）")
    void subscribeAndUnsubscribeReturnNoContent() {
        ResponseEntity<Void> subscribed = controller.subscribe("c1", new SubscribeRequest("alerts"));
        ResponseEntity<Void> unsubscribed = controller.unsubscribe("c1", new SubscribeRequest("alerts"));

        assertThat(subscribed.getStatusCode().value()).isEqualTo(204);
        assertThat(subscribed.getBody()).isNull();
        assertThat(unsubscribed.getStatusCode().value()).isEqualTo(204);
        verify(broadcaster).subscribe("c1", "alerts");
        verify(broadcaster).unsubscribe("c1", "alerts");
    }

    @Test
    @DisplayName("断开返回被断开的连接条数")
    void disconnectReturnsClosedCount() {
        when(broadcaster.disconnect("c1")).thenReturn(2);

        ResponseEntity<DisconnectView> response = controller.disconnect("c1");

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).isEqualTo(new DisconnectView("c1", 2));
    }

    @Test
    @DisplayName("统计：连接数、频道数、事件序号、缓冲条数、心跳轮次、在线 client 数各取各的源")
    void statsAggregateRealState() {
        registry.add(ClientConnection.open("s1", "c1", "orders", new SseEmitter()));
        registry.add(ClientConnection.open("s2", "c1", "alerts", new SseEmitter()));
        registry.add(ClientConnection.open("s3", "c2", null, new SseEmitter()));
        replayBuffer.next("orders", "order-status", "A");
        replayBuffer.next("orders", "order-status", "B");
        when(heartbeat.count()).thenReturn(9L);

        SseStatsView stats = controller.stats();

        assertThat(stats.connections()).isEqualTo(3);
        assertThat(stats.channels()).as("orders/alerts 两个频道").isEqualTo(2);
        assertThat(stats.events()).as("当前事件序号").isEqualTo(2);
        assertThat(stats.buffered()).isEqualTo(2);
        assertThat(stats.heartbeats()).isEqualTo(9);
        assertThat(stats.onlineClient()).as("c1 有两条连接，只算一个人").isEqualTo(2);
    }
}