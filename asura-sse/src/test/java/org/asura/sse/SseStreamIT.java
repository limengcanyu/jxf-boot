package org.asura.sse;

import org.asura.sse.domain.OrderStatus;
import org.asura.sse.service.OrderEventService;
import org.asura.sse.connection.ConnectionRegistry;
import org.asura.sse.connection.EventReplayBuffer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 真连接上的 SSE 行为：欢迎事件、业务推送、心跳、断线补发。
 * <p>
 * 用随机端口起真实容器，用 JDK HttpClient 读流——这些正是 MockMvc 测不出来的部分。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "sse.timeout=20s",
        "sse.heartbeat-interval=300ms",
        "sse.replay-buffer-size=50"
})
class SseStreamIT {

    /** 复用同一个客户端：SSE 用例多，每个都 new 一个会堆到对端拒绝连接。 */
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private static final String CHANNEL = OrderEventService.CHANNEL;

    @LocalServerPort
    private int port;

    @Autowired
    private ConnectionRegistry registry;

    @Autowired
    private EventReplayBuffer replayBuffer;

    @Autowired
    private OrderEventService orderEventService;

    @BeforeEach
    void setUp() {
        registry.clear();
        replayBuffer.clear();
        orderEventService.reset();
    }

    @Test
    @DisplayName("建流响应带 no-cache 与 X-Accel-Buffering: no——否则中间层会把帧攒起来")
    void streamResponseTellsCachesAndProxiesNotToBuffer() throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/events/c-header?channel=" + CHANNEL))
                .timeout(Duration.ofSeconds(3))
                .header("Accept", "text/event-stream")
                .GET()
                .build();

        HttpResponse<Void> response = HTTP.send(request, HttpResponse.BodyHandlers.discarding());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Cache-Control")).contains("no-cache");
        assertThat(response.headers().firstValue("X-Accel-Buffering")).contains("no");
    }

    @Test
    @DisplayName("连接建立后立即收到 connected 事件，带 sessionId 与心跳间隔")
    void connectSendsWelcomeEvent() throws Exception {
        try (SseTestClient client = SseTestClient.open(port, "c-welcome", null, CHANNEL)) {
            assertThat(client.statusCode()).isEqualTo(200);
            assertThat(client.contentType()).startsWith("text/event-stream");

            SseTestClient.Block welcome = client.awaitBlock(block -> "connected".equals(block.event()),
                    Duration.ofSeconds(5));

            assertThat(welcome.data()).contains("\"clientId\":\"c-welcome\"");
            assertThat(welcome.data()).contains("\"heartbeatMillis\":300");
            assertThat(registry.size()).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("订单状态变更推给订阅了 orders 频道的连接，带事件 id 与结构化数据")
    void orderStatusIsPushedToSubscriber() throws Exception {
        try (SseTestClient client = SseTestClient.open(port, "c-push", null, CHANNEL)) {
            client.awaitBlock(block -> "connected".equals(block.event()), Duration.ofSeconds(5));

            updateStatus("ORD-1", "PAID");

            SseTestClient.Block event = client.awaitBlock(
                    block -> "order-status".equals(block.event()), Duration.ofSeconds(5));

            assertThat(event.id()).isEqualTo("1");
            assertThat(event.data()).contains("\"orderNo\":\"ORD-1\"").contains("\"status\":\"PAID\"");
        }
    }

    @Test
    @DisplayName("没订阅该频道的连接收不到，避免把别人的订单推给无关页面")
    void connectionWithoutChannelDoesNotReceiveChannelEvents() throws Exception {
        try (SseTestClient other = SseTestClient.open(port, "c-alerts", null, "alerts")) {
            other.awaitBlock(block -> "connected".equals(block.event()), Duration.ofSeconds(5));

            updateStatus("ORD-1", "SHIPPED");

            // 等一个心跳，证明连接活着、只是没有该频道的事件
            SseTestClient.Block next = other.nextBlock(Duration.ofSeconds(5));
            assertThat(next.comment()).as("收到的是心跳注释，而不是 order-status").isTrue();
        }
    }

    @Test
    @DisplayName("心跳按间隔发出注释行，中间层不会把空闲连接掐掉")
    void heartbeatKeepsConnectionAlive() throws Exception {
        try (SseTestClient client = SseTestClient.open(port, "c-heartbeat", null, CHANNEL)) {
            client.awaitBlock(block -> "connected".equals(block.event()), Duration.ofSeconds(5));

            SseTestClient.Block beat = client.awaitBlock(SseTestClient.Block::comment, Duration.ofSeconds(5));
            assertThat(beat.comment()).isTrue();
        }
    }

    @Test
    @DisplayName("断线重连带 Last-Event-ID，能补上断线期间错过的事件")
    void replayMissedEventsOnReconnect() throws Exception {
        long lastSeen;
        try (SseTestClient first = SseTestClient.open(port, "c-replay", null, CHANNEL)) {
            first.awaitBlock(block -> "connected".equals(block.event()), Duration.ofSeconds(5));
            updateStatus("ORD-1", "PAID");
            SseTestClient.Block received = first.awaitBlock(
                    block -> "order-status".equals(block.event()), Duration.ofSeconds(5));
            lastSeen = Long.parseLong(received.id());
        }

        // 断线期间发生的事件：没人收，但进了回放缓冲
        updateStatus("ORD-1", "SHIPPED");

        try (SseTestClient reconnected = SseTestClient.open(port, "c-replay", lastSeen, CHANNEL)) {
            reconnected.awaitBlock(block -> "connected".equals(block.event()), Duration.ofSeconds(5));
            SseTestClient.Block replayed = reconnected.awaitBlock(
                    block -> "order-status".equals(block.event()), Duration.ofSeconds(5));

            assertThat(replayed.id()).isEqualTo(String.valueOf(lastSeen + 1));
            assertThat(replayed.data()).contains("\"status\":\"SHIPPED\"");
        }
    }

    @Test
    @DisplayName("Last-Event-ID 为 0 或负数：按首次连接处理，不把缓冲里的历史事件重放一遍")
    void nonPositiveWatermarkIsTreatedAsFirstConnect() throws Exception {
        // 连接之前先攒下三条历史：没人订阅也进缓冲
        updateStatus("ORD-1", "PAID");
        updateStatus("ORD-1", "SHIPPED");
        updateStatus("ORD-2", "PAID");

        for (long watermark : new long[]{0L, -1L}) {
            try (SseTestClient client = SseTestClient.open(port, "c-zero-" + watermark, watermark, CHANNEL)) {
                // 欢迎事件照发
                client.awaitBlock(block -> "connected".equals(block.event()), Duration.ofSeconds(5));

                // 再发一条新事件：只该收到这一条，前面三条不能重放
                updateStatus("ORD-1", "DELIVERED");
                long publishedAt = replayBuffer.currentSequence();
                SseTestClient.Block received = client.awaitBlock(
                        block -> "order-status".equals(block.event()), Duration.ofSeconds(5));

                // 重放历史的话，这里收到的会是 id=1 那条 PAID
                assertThat(received.id())
                        .as("水位 %s 时第一条业务事件必须是刚发布的 id=%s，不能是历史 id", watermark, publishedAt)
                        .isEqualTo(String.valueOf(publishedAt));
            }
        }
    }

    @Test
    @DisplayName("断太久：要的那一段已被淘汰，先收到 replay-gap 再收剩下的，客户端才知道要全量刷新")
    void replayAnnouncesGapWhenBufferOverflowed() throws Exception {
        // 缓冲 50：连发 60 条后只剩 11..60，最老的是 11
        for (int i = 0; i < 60; i++) {
            orderEventService.updateStatus("ORD-1", OrderStatus.PAID, "gap-" + i);
        }

        try (SseTestClient client = SseTestClient.open(port, "c-gap", 1L, CHANNEL)) {
            client.awaitBlock(block -> "connected".equals(block.event()), Duration.ofSeconds(5));

            SseTestClient.Block gap = client.awaitBlock(
                    block -> "replay-gap".equals(block.event()), Duration.ofSeconds(5));

            assertThat(gap.data()).contains("\"requestedFrom\":1").contains("\"oldestAvailable\":11");
            assertThat(gap.id()).as("缺口提示不是事件流里的一条，不能带 id").isNull();
            // 缺口之后仍会把还能补的补上，客户端不必整页刷新到底
            assertThat(client.awaitBlock(block -> "order-status".equals(block.event()), Duration.ofSeconds(5)))
                    .isNotNull();
        }
    }

    @Test
    @DisplayName("客户端水位超前（服务重启后序号归零 / 连到了别的节点）也要先收 replay-gap")
    void replayAnnouncesGapWhenClientIsAhead() throws Exception {
        updateStatus("ORD-1", "PAID");

        try (SseTestClient client = SseTestClient.open(port, "c-ahead", 9999L, CHANNEL)) {
            client.awaitBlock(block -> "connected".equals(block.event()), Duration.ofSeconds(5));

            SseTestClient.Block gap = client.awaitBlock(
                    block -> "replay-gap".equals(block.event()), Duration.ofSeconds(5));

            assertThat(gap.data()).contains("\"requestedFrom\":9999");
            assertThat(gap.id()).as("缺口提示不是事件流里的一条，不能带 id").isNull();
        }
    }

    private void updateStatus(String orderNo, String status) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + "/api/orders/" + orderNo + "/status"))
                .header("Content-Type", "application/json")
                .timeout(Duration.ofSeconds(5))
                .POST(HttpRequest.BodyPublishers.ofString("{\"status\":\"" + status + "\",\"remark\":\"test\"}"))
                .build();
        HttpResponse<String> response = HTTP
                .send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as("改状态应成功：%s", response.body()).isEqualTo(200);
    }
}