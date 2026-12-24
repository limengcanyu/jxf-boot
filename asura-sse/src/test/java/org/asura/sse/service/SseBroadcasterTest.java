package org.asura.sse.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.asura.sse.config.SseProperties;
import org.asura.sse.connection.ClientConnection;
import org.asura.sse.connection.ConnectionRegistry;
import org.asura.sse.connection.EventReplayBuffer;
import org.asura.sse.domain.SseEvent;
import org.asura.sse.exception.ClientNotFoundException;
import org.asura.sse.service.SseBroadcaster.ConnectedPayload;
import org.asura.sse.service.SseBroadcaster.PublishOutcome;
import org.asura.sse.service.SseBroadcaster.ReplayGapPayload;
import org.junit.jupiter.api.DisplayName;
import org.slf4j.LoggerFactory;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 广播器的单元测试。
 * <p>
 * 不用 MockMvc：{@link SseEmitter} 在没有 handler 时会把每次发送暂存在
 * {@code earlySendAttempts} 里，正好可以当"客户端收到了什么"的观测点——既能断言业务数据体，
 * 也能断言真正写进流的 {@code id:}/{@code event:} 行。
 * <p>
 * 重点覆盖三条一旦写错就"线上静默出错"的路径：<b>发送失败必须注销</b>（否则死连接堆积）、
 * <b>回放必须按频道过滤</b>（否则把别人的订单推给你）、<b>三个回调都要能注销且重复注销不炸</b>。
 */
class SseBroadcasterTest {

    private static final SseProperties PROPERTIES = new SseProperties(
            Duration.ofMinutes(5), Duration.ofSeconds(15), 10, List.of("*"));

    private final ConnectionRegistry registry = new ConnectionRegistry();
    private final EventReplayBuffer replayBuffer = new EventReplayBuffer(PROPERTIES);
    private final SseBroadcaster broadcaster = new SseBroadcaster(registry, replayBuffer, PROPERTIES);

    @Test
    @DisplayName("建连接：注册进表、按 channel 订阅、发一条带 sessionId 与心跳间隔的欢迎事件")
    void connectRegistersConnectionAndSendsWelcome() {
        SseEmitter emitter = broadcaster.connect("c1", "orders", null);

        assertThat(registry.size()).isEqualTo(1);
        ClientConnection connection = registry.byClientId("c1").get(0);
        assertThat(connection.channels()).containsExactly("orders");
        assertThat(connection.connectedAt()).isNotNull();
        // 超时按配置透传给容器：5 分钟
        assertThat(emitter.getTimeout()).isEqualTo(300_000L);

        List<Object> sent = sentData(emitter);
        assertThat(payloads(sent)).singleElement().isInstanceOf(ConnectedPayload.class);
        ConnectedPayload welcome = (ConnectedPayload) payloads(sent).get(0);
        assertThat(welcome.sessionId()).isEqualTo(connection.sessionId());
        assertThat(welcome.clientId()).isEqualTo("c1");
        assertThat(welcome.heartbeatMillis()).isEqualTo(15_000L);
        // 欢迎事件没有 id（id=0 不写进流），但有 event 名，前端靠它触发首次回调
        assertThat(wireText(sent)).contains("event:connected").doesNotContain("id:");
    }

    @Test
    @DisplayName("channel 为 null 或空白时不算订阅任何频道，但仍能被全局事件命中")
    void connectWithoutChannelSubscribesNothing() {
        broadcaster.connect("c1", null, null);
        broadcaster.connect("c2", "   ", null);

        assertThat(registry.byClientId("c1").get(0).channels()).isEmpty();
        assertThat(registry.byClientId("c2").get(0).channels()).isEmpty();
        // 全局事件（channel=null）人人有份
        assertThat(registry.byChannel(null)).hasSize(2);
        assertThat(registry.byChannel("orders")).isEmpty();
    }

    @Test
    @DisplayName("带 Last-Event-ID 重连：从该 id 之后补发，补的是真正写进流的 id")
    void connectWithLastEventIdReplaysMissedEvents() {
        broadcaster.publish("orders", "order-status", new TestPayload("A"));
        broadcaster.publish("orders", "order-status", new TestPayload("B"));
        broadcaster.publish("orders", "order-status", new TestPayload("C"));

        SseEmitter emitter = broadcaster.connect("c1", "orders", 1L);

        List<Object> sent = sentData(emitter);
        List<Object> payloads = payloads(sent);
        assertThat(payloads).hasSize(3);
        assertThat(payloads.get(0)).isInstanceOf(ConnectedPayload.class);
        assertThat(payloads.subList(1, 3)).containsExactly(new TestPayload("B"), new TestPayload("C"));
        assertThat(wireText(sent)).contains("id:2").contains("id:3").doesNotContain("id:1");
        assertThat(wireText(sent)).as("没缺口就不要发缺口提示").doesNotContain("replay-gap");
    }

    @Test
    @DisplayName("水位为 0 或负数：当作首次连接，不补发也不发缺口提示")
    void replayTreatsNonPositiveWatermarkAsFirstConnect() {
        broadcaster.publish("orders", "order-status", new TestPayload("A"));
        broadcaster.publish("orders", "order-status", new TestPayload("B"));

        for (long watermark : new long[]{0L, -1L, -99L}) {
            SseEmitter emitter = new SseEmitter();
            ClientConnection connection = ClientConnection.open("s-first-" + watermark, "c-first", "orders", emitter);
            registry.add(connection);

            // after(0) 会返回缓冲里全部事件；不短路就是把历史当成新事件重放
            assertThat(broadcaster.replay(connection, watermark))
                    .as("水位 %s 不该补发任何事件", watermark)
                    .isZero();
            assertThat(sentData(emitter))
                    .as("连 replay-gap 也不发：首次连接没有丢东西")
                    .isEmpty();
        }
    }

    @Test
    @DisplayName("补发有缺口：先发一条 replay-gap 再补还能补的，不能装作补齐了")
    void replayAnnouncesGapBeforeSendingWhatIsLeft() {
        // 容量 10：发 12 条后缓冲只剩 3..12
        for (int i = 0; i < 12; i++) {
            broadcaster.publish("orders", "order-status", new TestPayload("E" + i));
        }
        SseEmitter emitter = new SseEmitter();
        ClientConnection connection = ClientConnection.open("s-gap", "c-gap", "orders", emitter);
        registry.add(connection);

        int replayed = broadcaster.replay(connection, 1L);

        assertThat(replayed).isEqualTo(10);
        List<Object> payloads = payloads(sentData(emitter));
        assertThat(payloads.get(0)).as("缺口提示必须排在最前面").isEqualTo(new ReplayGapPayload(1L, 3L));
        assertThat(payloads).hasSize(11);
        // 缺口提示本身不是事件流里的一条：不带 id，客户端不能把它当 Last-Event-ID 回带
        String wire = wireText(sentData(emitter));
        assertThat(wire).contains("event:replay-gap");
        assertThat(wire).startsWith("event:replay-gap");
    }

    @Test
    @DisplayName("客户端 id 比本实例最大序号还大：也要先发 replay-gap，不能说「补发 0 条」就完了")
    void replayAnnouncesGapWhenClientIsAhead() {
        broadcaster.publish("orders", "order-status", new TestPayload("A"));
        broadcaster.publish("orders", "order-status", new TestPayload("B"));
        SseEmitter emitter = new SseEmitter();
        ClientConnection connection = ClientConnection.open("s-ahead", "c-ahead", "orders", emitter);
        registry.add(connection);

        // 服务重启后客户端仍揣着上一轮的 99
        int replayed = broadcaster.replay(connection, 99L);

        assertThat(replayed).as("没有可补的事件").isZero();
        List<Object> payloads = payloads(sentData(emitter));
        assertThat(payloads).singleElement()
                .as("必须明确告诉客户端它所处的位置本实例没有")
                .isEqualTo(new ReplayGapPayload(99L, 1L));
        String wire = wireText(sentData(emitter));
        assertThat(wire).contains("event:replay-gap");
        assertThat(wire).as("缺口提示不带 id，不能被当成 Last-Event-ID 回带").doesNotContain("id:");
    }

    @Test
    @DisplayName("补发按频道过滤：别的频道的事件不会补给你，全局事件会")
    void replayOnlySendsSubscribedChannels() {
        // 先把水位推到 1：0 与负数按"首次连接"短路，不再补发任何东西
        broadcaster.publish("alerts", "warmup", new TestPayload("W"));
        broadcaster.publish("orders", "order-status", new TestPayload("A"));
        broadcaster.publish("alerts", "alert", new TestPayload("B"));
        broadcaster.publish(null, "global", new TestPayload("C"));

        SseEmitter emitter = broadcaster.connect("c1", "orders", 1L);

        assertThat(payloads(sentData(emitter)))
                .filteredOn(payload -> !(payload instanceof ConnectedPayload))
                .containsExactly(new TestPayload("A"), new TestPayload("C"));
    }

    @Test
    @DisplayName("发布：先入回放缓冲，再只发给订阅了该频道的连接，targets 与 delivered 相等")
    void publishDeliversToMatchingConnections() {
        broadcaster.connect("c1", "orders", null);
        broadcaster.connect("c2", "orders", null);
        SseEmitter other = broadcaster.connect("c3", "alerts", null);

        PublishOutcome outcome = broadcaster.publish("orders", "order-status", new TestPayload("A"));

        assertThat(outcome.event().id()).isEqualTo(1L);
        assertThat(outcome.event().channel()).isEqualTo("orders");
        assertThat(outcome.event().type()).isEqualTo("order-status");
        assertThat(outcome.targets()).isEqualTo(2);
        assertThat(outcome.delivered()).isEqualTo(2);
        // 缓冲里有，别人频道的那条连接一条都没收到（只有欢迎事件）
        assertThat(replayBuffer.size()).isEqualTo(1);
        assertThat(payloads(sentData(other))).hasSize(1);
    }

    @Test
    @DisplayName("发送失败即注销：delivered 少一条，死连接不会留在表里")
    void publishDropsBrokenConnection() {
        SseEmitter healthy = broadcaster.connect("c1", "orders", null);
        SseEmitter broken = broadcaster.connect("c2", "orders", null);
        replaceEmitter(broken, new FailingEmitter());

        PublishOutcome outcome = broadcaster.publish("orders", "order-status", new TestPayload("A"));

        assertThat(outcome.targets()).isEqualTo(2);
        assertThat(outcome.delivered()).as("一条写失败，只算一条送达").isEqualTo(1);
        assertThat(registry.size()).as("失败的那条已被注销").isEqualTo(1);
        assertThat(registry.byClientId("c2")).isEmpty();
        List<Object> received = payloads(sentData(healthy));
        assertThat(received).hasSize(2);
        assertThat(received.get(0)).isInstanceOf(ConnectedPayload.class);
        assertThat(received.get(1)).isEqualTo(new TestPayload("A"));
    }

    @Test
    @DisplayName("容器已经自己结束了请求：completeWithError 抛 IllegalStateException 属正常竞态，不能冒到发布方")
    void abortToleratesAlreadyClosedRequest() {
        SseEmitter original = broadcaster.connect("c1", "orders", null);
        ExplodingErrorEmitter closed = new ExplodingErrorEmitter();
        replaceEmitter(original, closed);

        assertThatCode(() -> broadcaster.publish("orders", "order-status", new TestPayload("A")))
                .doesNotThrowAnyException();
        assertThat(registry.size()).isZero();
    }

    @Test
    @DisplayName("发送失败：除摘表外还要结束异步请求（timeout=0 时否则永不释放）")
    void sendFailureCompletesTheEmitter() {
        SseEmitter original = broadcaster.connect("c1", "orders", null);
        FailingEmitter broken = new FailingEmitter();
        replaceEmitter(original, broken);

        broadcaster.publish("orders", "order-status", new TestPayload("A"));

        assertThat(registry.size()).isZero();
        assertThat(broken.completedWithError()).as("必须让容器结束这条异步请求").isEqualTo(1);
    }

    @Test
    @DisplayName("没人订阅时事件仍然进缓冲：delivered=0 不是错误，客户端可用 eventId 回查")
    void publishKeepsEventWhenNobodyListens() {
        PublishOutcome outcome = broadcaster.publish("orders", "order-status", new TestPayload("A"));

        assertThat(outcome.targets()).isZero();
        assertThat(outcome.delivered()).isZero();
        assertThat(replayBuffer.after(0)).extracting(SseEvent::id).containsExactly(1L);
    }

    @Test
    @DisplayName("订阅/退订作用于该 client 的全部连接（多标签页），未知 client 抛 404 语义的异常")
    void subscribeAndUnsubscribeAffectAllConnectionsOfClient() {
        broadcaster.connect("c1", "orders", null);
        broadcaster.connect("c1", null, null);

        broadcaster.subscribe("c1", "alerts");
        assertThat(registry.byClientId("c1"))
                .extracting(connection -> Set.copyOf(connection.channels()))
                .containsExactlyInAnyOrder(Set.of("orders", "alerts"), Set.of("alerts"));

        broadcaster.unsubscribe("c1", "orders");
        // 退订作用于该 client 的所有连接，没订阅过的那条不受影响
        assertThat(registry.byClientId("c1")).allSatisfy(connection ->
                assertThat(connection.channels()).containsExactly("alerts"));

        assertThatThrownBy(() -> broadcaster.subscribe("ghost", "orders"))
                .isInstanceOf(ClientNotFoundException.class)
                .hasMessageContaining("ghost");
        assertThatThrownBy(() -> broadcaster.unsubscribe("ghost", "orders"))
                .isInstanceOf(ClientNotFoundException.class)
                .hasMessageContaining("ghost");
    }

    @Test
    @DisplayName("主动断开：关闭该 client 全部连接并返回条数，再次断开返回 0")
    void disconnectClosesAllConnections() {
        SseEmitter first = broadcaster.connect("c1", "orders", null);
        SseEmitter second = broadcaster.connect("c1", "alerts", null);
        broadcaster.connect("c2", "orders", null);

        assertThat(broadcaster.disconnect("c1")).isEqualTo(2);

        assertThat(registry.byClientId("c1")).isEmpty();
        assertThat(registry.size()).isEqualTo(1);
        assertThat(isCompleted(first)).isTrue();
        assertThat(isCompleted(second)).isTrue();
        assertThat(broadcaster.disconnect("c1")).isZero();
    }

    @Test
    @DisplayName("关闭时 emitter 抛 IllegalStateException 也要被吞掉，不能连累后面的连接")
    void disconnectSwallowsIllegalStateFromComplete() {
        SseEmitter emitter = broadcaster.connect("c1", "orders", null);
        replaceEmitter(emitter, new ExplodingCompleteEmitter());

        assertThat(broadcaster.disconnect("c1")).isEqualTo(1);
        assertThat(registry.size()).isZero();
    }

    @Test
    @DisplayName("心跳：发注释行给所有连接，写失败的立刻清掉")
    void heartbeatCountsAliveAndDropsDead() {
        broadcaster.connect("c1", "orders", null);
        SseEmitter broken = broadcaster.connect("c2", "orders", null);
        FailingEmitter dead = new FailingEmitter();
        replaceEmitter(broken, dead);

        assertThat(broadcaster.heartbeat()).as("只有一条写成功").isEqualTo(1);
        assertThat(registry.size()).isEqualTo(1);
        assertThat(registry.byClientId("c2")).isEmpty();
        assertThat(dead.completedWithError()).as("心跳写失败同样要结束这条异步请求").isEqualTo(1);
    }

    @Test
    @DisplayName("onCompletion 回调注销连接")
    void completionCallbackDropsConnection() {
        SseEmitter emitter = broadcaster.connect("c1", "orders", null);

        callback(emitter, "completionCallback").run();

        assertThat(registry.size()).isZero();
        // 重复注销是正常场景（超时与 onError 可能同时到），不能抛
        callback(emitter, "completionCallback").run();
        assertThat(registry.size()).isZero();
    }

    @Test
    @DisplayName("onTimeout 回调先注销再 complete，避免容器一直挂着连接")
    void timeoutCallbackDropsAndCompletes() {
        SseEmitter emitter = broadcaster.connect("c1", "orders", null);

        callback(emitter, "timeoutCallback").run();

        assertThat(registry.size()).isZero();
        assertThat(isCompleted(emitter)).isTrue();
    }

    @Test
    @DisplayName("onError 回调注销连接")
    void errorCallbackDropsConnection() {
        SseEmitter emitter = broadcaster.connect("c1", "orders", null);

        errorCallback(emitter).accept(new IOException("客户端掉线"));

        assertThat(registry.size()).isZero();
    }

    @Test
    @DisplayName("水位超前与真有缺口必须给出不同告警：一个要全量刷新，一个是漏了若干条")
    void replayWarnsDifferentlyForAheadAndGap() {
        ListAppender<ILoggingEvent> appender = attachLogAppender();
        try {
            // 容量 10：发 15 条把前 5 条挤掉，水位 1 才真的落在"已淘汰"区间里
            for (int i = 1; i <= 15; i++) {
                broadcaster.publish("orders", "order-status", new TestPayload("P" + i));
            }
            SseEmitter emitter = broadcaster.connect("c1", "orders", null);

            ClientConnection connection = ClientConnection.open("s-replay", "c1", "orders", emitter);
            broadcaster.replay(connection, 1L);
            List<String> gapMessages = messages(appender);
            broadcaster.replay(connection, 99L);
            List<String> aheadMessages = messages(appender);

            assertThat(gapMessages).anySatisfy(message -> assertThat(message).contains("断线补发有缺口"));
            assertThat(aheadMessages).anySatisfy(message -> assertThat(message).contains("超过本实例最大序号"));
            assertThat(gapMessages).noneSatisfy(message -> assertThat(message).contains("超过本实例最大序号"));
        } finally {
            detachLogAppender(appender);
        }
    }

    @Test
    @DisplayName("补发时通道已断：replay 返回 0 并注销，不抛异常")
    void replayDropsConnectionWhenSendFails() {
        // 水位 1 之后还有一条要补，才有"发送失败"的机会
        broadcaster.publish("orders", "order-status", new TestPayload("A"));
        broadcaster.publish("orders", "order-status", new TestPayload("B"));
        ClientConnection broken = ClientConnection.open("s-broken", "c9", "orders", new FailingEmitter());
        registry.add(broken);

        int replayed = broadcaster.replay(broken, 1L);

        // 补发是把"断线期间漏的"补上，通道本身已经断了就只能放弃——返回 0 而不是抛出去打断请求线程
        assertThat(replayed).isZero();
        assertThat(registry.bySessionId("s-broken")).isEmpty();
    }

    @Test
    @DisplayName("type 为 null 或空白时不写 event 行，只写 data")
    void publishWithoutTypeOmitsEventLine() {
        SseEmitter emitter = broadcaster.connect("c1", "orders", null);

        broadcaster.publish("orders", null, new TestPayload("no-type"));
        broadcaster.publish("orders", "   ", new TestPayload("blank-type"));

        String wire = wireText(sentData(emitter));
        // 全流里只应有一条 event: 行，就是欢迎事件；两条无 type 的事件不能被写成 "event:" 空行
        assertThat(wire).contains("event:connected");
        assertThat(wire.split("event:", -1)).as("只允许欢迎事件带 event 行").hasSize(2);
        // id 仍然要写：客户端靠它做 Last-Event-ID
        assertThat(wire).contains("id:1").contains("id:2");
    }

    /**
     * 用同一个 sessionId 换掉表里的 emitter，模拟"连接还在表里但通道已经断了"。
     */
    private void replaceEmitter(SseEmitter old, SseEmitter replacement) {
        ClientConnection connection = registry.all().stream()
                .filter(candidate -> candidate.emitter() == old)
                .findFirst()
                .orElseThrow();
        registry.add(ClientConnection.open(
                connection.sessionId(), connection.clientId(), connection.channels().iterator().next(), replacement));
    }

    @SuppressWarnings("unchecked")
    private static List<Object> sentData(SseEmitter emitter) {
        Collection<?> attempts = (Collection<?>) ReflectionTestUtils.getField(emitter, "earlySendAttempts");
        return attempts.stream()
                .map(entry -> (Object) ReflectionTestUtils.invokeMethod(entry, "getData"))
                .toList();
    }

    private static List<Object> payloads(List<Object> sent) {
        return sent.stream().filter(data -> !(data instanceof String)).toList();
    }

    private static String wireText(List<Object> sent) {
        return sent.stream().filter(String.class::isInstance).map(String.class::cast).collect(Collectors.joining());
    }

    private static ListAppender<ILoggingEvent> attachLogAppender() {
        Logger logger = (Logger) LoggerFactory.getLogger(SseBroadcaster.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        logger.setLevel(Level.DEBUG);
        return appender;
    }

    private static void detachLogAppender(ListAppender<ILoggingEvent> appender) {
        Logger logger = (Logger) LoggerFactory.getLogger(SseBroadcaster.class);
        logger.detachAppender(appender);
        logger.setLevel(null);
    }

    private static List<String> messages(ListAppender<ILoggingEvent> appender) {
        return appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }

    private static boolean isCompleted(SseEmitter emitter) {
        return Boolean.TRUE.equals(ReflectionTestUtils.getField(emitter, "complete"));
    }

    private static Runnable callback(SseEmitter emitter, String field) {
        return (Runnable) ReflectionTestUtils.getField(emitter, field);
    }

    @SuppressWarnings("unchecked")
    private static Consumer<Throwable> errorCallback(SseEmitter emitter) {
        return (Consumer<Throwable>) ReflectionTestUtils.getField(emitter, "errorCallback");
    }

    /** 贴近真实用法的数据体：对象交给 Jackson 序列化，而不是拼好的字符串。 */
    record TestPayload(String value) {
    }

    /** 模拟写失败：客户端已经断开，socket 抛 IOException。 */
    static class FailingEmitter extends SseEmitter {

        private int completedWithError;

        @Override
        public void send(SseEventBuilder builder) throws IOException {
            throw new IOException("Broken pipe");
        }

        /** 未初始化 handler 的 emitter 调父类实现会 NPE，这里只记录调用。 */
        @Override
        public void completeWithError(Throwable failure) {
            completedWithError++;
        }

        int completedWithError() {
            return completedWithError;
        }
    }

    /** 写失败 + 容器已经自己结束了请求：completeWithError 抛 IllegalStateException。 */
    static class ExplodingErrorEmitter extends FailingEmitter {

        @Override
        public void completeWithError(Throwable failure) {
            throw new IllegalStateException("ResponseBodyEmitter has already completed");
        }
    }

    /** 模拟容器侧状态已失效：complete() 抛 IllegalStateException。 */
    static class ExplodingCompleteEmitter extends SseEmitter {

        @Override
        public void complete() {
            throw new IllegalStateException("ResponseBodyEmitter has already completed");
        }
    }

    @Test
    @DisplayName("并发发布：序号在锁内分配、发送在锁外，两个线程就能把 1 和 2 发反")
    void concurrentPublishesArriveInIdOrder() throws Exception {
        // 客户端只有一个 socket，谁先写谁先到。id=2 先到、id=1 后到的话，
        // 浏览器把 Last-Event-ID 记成 2，接着 id=1 才到——重连时 after(2) 永远不会再补它，
        // 这条事件就永久丢了（不是"重复"，是"丢"）。
        CountDownLatch firstSendEntered = new CountDownLatch(1);
        CountDownLatch releaseFirstSend = new CountDownLatch(1);
        SlowEmitter slow = new SlowEmitter(firstSendEntered, releaseFirstSend);
        registry.add(ClientConnection.open("s1", "c1", "orders", slow));

        Thread first = new Thread(() -> broadcaster.publish("orders", "order-status", "first"));
        first.start();
        assertThat(firstSendEntered.await(5, TimeUnit.SECONDS)).as("第一线程应已进入发送").isTrue();

        Thread second = new Thread(() -> broadcaster.publish("orders", "order-status", "second"));
        second.start();
        second.join(1000);
        releaseFirstSend.countDown();
        first.join(5000);
        second.join(5000);

        List<String> frames = slow.frames();
        assertThat(frames).as("同一条连接上的事件必须按 id 递增到达").hasSize(2);
        assertThat(frames.get(0)).as("先到的应该是 id:1").contains("id:1");
        assertThat(frames.get(1)).as("后到的应该是 id:2").contains("id:2");
    }

    /** 第一次发送就卡住的 emitter：把"发送"这一步人为拉长，让两个并发 publish 真的能交错。 */
    private static final class SlowEmitter extends SseEmitter {

        private final List<String> frames = Collections.synchronizedList(new ArrayList<>());
        private final java.util.concurrent.atomic.AtomicBoolean blocked = new java.util.concurrent.atomic.AtomicBoolean();
        private final CountDownLatch entered;
        private final CountDownLatch release;

        private SlowEmitter(CountDownLatch entered, CountDownLatch release) {
            this.entered = entered;
            this.release = release;
        }

        @Override
        public void send(SseEventBuilder builder) {
            // SseEventBuilderImpl 没有 toString，build() 出来是一组 "id:1\n" / "event:x\n" / data
            String frame = builder.build().stream()
                    .map(element -> String.valueOf(element.getData()))
                    .filter(text -> text.startsWith("id:") || text.equals("first") || text.equals("second"))
                    .collect(java.util.stream.Collectors.joining("|"));
            // 只卡住第一次调用：第二次必须能立刻写出去，否则测不出"谁先到"
            if (blocked.compareAndSet(false, true)) {
                entered.countDown();
                try {
                    release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
            frames.add(frame);
        }

        List<String> frames() {
            return frames;
        }
    }
}
