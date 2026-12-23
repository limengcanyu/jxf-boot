package org.asura.sse.service;

import org.asura.sse.config.SseProperties;
import org.asura.sse.domain.SseEvent;
import org.asura.sse.exception.ClientNotFoundException;
import org.asura.sse.connection.ClientConnection;
import org.asura.sse.connection.ConnectionRegistry;
import org.asura.sse.connection.EventReplayBuffer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

/**
 * SSE 的核心：建连接、发事件、断线补发。
 * <p>
 * 几个关键决定：
 * <ul>
 *   <li><b>不自己建线程池</b>。旧实现每次广播都往 {@code Executors.newCachedThreadPool()} 里丢任务，
 *       线程数无上限、永不关闭，客户端一多就是线程爆炸。SSE 的 {@code send()} 只是写入容器缓冲区，
 *       在调用线程上做就够了；真要削峰，得有界队列 + 明确的拒绝策略。</li>
 *   <li><b>发送失败立刻注销</b>。SSE 没有"连接还活着吗"的探测接口，唯一可靠的信号就是写失败。
 *       漏掉这一步，死连接会一直留在内存里，消息发进去石沉大海。</li>
 *   <li><b>事件 id 单调递增</b>，浏览器断线重连时带 {@code Last-Event-ID}，服务端从缓冲里补。</li>
 * </ul>
 */
@Service
public class SseBroadcaster {

    private static final Logger log = LoggerFactory.getLogger(SseBroadcaster.class);

    private final ConnectionRegistry registry;
    private final EventReplayBuffer replayBuffer;
    private final SseProperties properties;

    /**
     * 序号分配与"写进连接"必须在同一个临界区。
     *
     * <p>改前 {@link EventReplayBuffer#next} 在锁内拿 id，{@code send} 在锁外写 socket：
     * 两个线程同时发布时，拿到 id=1 的线程可能还没写出去，拿到 id=2 的线程先写完了。
     * 客户端按到达顺序记 {@code Last-Event-ID}，于是先记成 2、紧接着才收到 1——
     * 而重连时 {@code after(2)} 永远不会再补 1，这条事件就是永久丢失，不是重复。
     * 实测：一个发送被卡住的连接，两线程发布后帧顺序是 {@code id:2} 在前。</p>
     *
     * <p>代价是发布之间串行：某个客户端的 socket 缓冲区满了会拖住其它发布。
     * 这是"正确性优先"的取舍——{@code SseEmitter.send} 只是写容器缓冲区，正常情况下是微秒级；
     * 真要隔离慢客户端，得给每条连接配独立队列，那是消息队列的事，不在本示例范围内。</p>
     */
    private final Object publishLock = new Object();

    public SseBroadcaster(ConnectionRegistry registry, EventReplayBuffer replayBuffer, SseProperties properties) {
        this.registry = registry;
        this.replayBuffer = replayBuffer;
        this.properties = properties;
    }

    /**
     * 建立连接。
     *
     * @param clientId    业务侧的客户端标识（用户、设备、订单页），同一 client 可开多条连接
     * @param channel     初始订阅的频道，可为空
     * @param lastEventId 浏览器重连时带的 {@code Last-Event-ID}，为 null 表示首次连接
     */
    public SseEmitter connect(String clientId, String channel, Long lastEventId) {
        String sessionId = UUID.randomUUID().toString();
        SseEmitter emitter = new SseEmitter(properties.timeout().toMillis());
        ClientConnection connection = ClientConnection.open(sessionId, clientId, channel, emitter);

        // 三个回调都会触发注销，重复注销必须是幂等的
        emitter.onCompletion(() -> drop(sessionId, "completed"));
        emitter.onTimeout(() -> {
            drop(sessionId, "timeout");
            emitter.complete();
        });
        emitter.onError(error -> drop(sessionId, "error: " + error.getMessage()));

        registry.add(connection);

        // 欢迎事件与补发也要和"实时发布"互斥：不互斥的话，客户端可能在补发之前先收到一条
        // 编号更大的实时事件，补发随后把更老的几条塞进来，前端看到的就是"新状态之后又回到旧状态"
        synchronized (publishLock) {
            // 欢迎事件带上 sessionId 与心跳间隔：前端可以据此决定多久没收到东西就该重连
            send(connection, new SseEvent(0L, null, "connected", new ConnectedPayload(
                    sessionId, clientId, properties.heartbeatInterval().toMillis()), java.time.Instant.now()));

            if (lastEventId != null) {
                replay(connection, lastEventId);
            }
        }

        log.info("SSE 连接建立 clientId={} sessionId={} channel={} lastEventId={} 当前连接数={}",
                clientId, sessionId, channel, lastEventId, registry.size());
        return emitter;
    }

    /**
     * 发布一条事件：先入回放缓冲，再发给匹配的连接。返回事件本身，调用方可拿到 id 做审计。
     */
    public PublishOutcome publish(String channel, String type, Object payload) {
        synchronized (publishLock) {
            SseEvent event = replayBuffer.next(channel, type, payload);
            List<ClientConnection> targets = registry.byChannel(channel);
            int delivered = 0;
            for (ClientConnection connection : targets) {
                if (send(connection, event)) {
                    delivered++;
                }
            }
            log.info("发布事件 id={} channel={} type={} 目标={} 送达={}",
                    event.id(), channel, type, targets.size(), delivered);
            return new PublishOutcome(event, targets.size(), delivered);
        }
    }

    /**
     * 断线补发。缓冲里已经不存在的部分补不回来——这是"尽力而为"，不是消息队列。
     * <p>
     * 两种"补不齐"都要说出来，否则客户端会以为自己看到的是完整状态：
     * <ul>
     *   <li>要的那一段已被淘汰（{@link EventReplayBuffer#hasGap(long)}）；</li>
     *   <li>客户端的 id 比本实例产生过的最大序号还大（{@link EventReplayBuffer#isAhead(long)}）——
     *       服务重启后序号归零、或多实例下连到了另一个节点，此时"补发 0 条"不是"你没漏"。</li>
     * </ul>
     * 两种情况下都先发一条 {@code replay-gap} 再补剩下的。
     */
    public int replay(ClientConnection connection, long lastEventId) {
        // 0 与负数都是"没有水位"，不是"从第 0 条开始补"：EventSource polyfill、部分 Java/Go 客户端
        // 初始化时就把 lastEventId 设成 0 并原样塞进请求头。真按 after(0) 走，会把缓冲里最多
        // replayBufferSize 条历史事件全部重放一遍——订单页一进来就把"已支付"弹 N 次。
        // hasGap(<=0) 已经返回 false，这里必须同步短路，否则两处判断口径不一致。
        if (lastEventId <= 0) {
            log.debug("水位为非正数，视为首次连接，不补发 sessionId={} lastEventId={}",
                    connection.sessionId(), lastEventId);
            return 0;
        }
        synchronized (publishLock) {
        boolean ahead = replayBuffer.isAhead(lastEventId);
        if (ahead || replayBuffer.hasGap(lastEventId)) {
            long oldest = replayBuffer.firstId();
            if (ahead) {
                log.warn("客户端水位超过本实例最大序号 sessionId={} lastEventId={} 当前最大={}，"
                                + "服务可能重启过或连到了别的节点，客户端需全量刷新",
                        connection.sessionId(), lastEventId, replayBuffer.currentSequence());
            }
            else {
                log.warn("断线补发有缺口 sessionId={} lastEventId={} 缓冲最老={}，客户端需全量刷新",
                        connection.sessionId(), lastEventId, oldest);
            }
            // id 保持 0：这条提示不属于事件流序号，不能被客户端当成 Last-Event-ID 回带
            send(connection, new SseEvent(0L, null, "replay-gap",
                    new ReplayGapPayload(lastEventId, oldest), java.time.Instant.now()));
        }
        List<SseEvent> missed = replayBuffer.after(lastEventId).stream()
                .filter(event -> connection.subscribedTo(event.channel()))
                .toList();
        int replayed = 0;
        for (SseEvent event : missed) {
            if (send(connection, event)) {
                replayed++;
            }
        }
        log.info("断线补发 sessionId={} lastEventId={} 补发={}", connection.sessionId(), lastEventId, replayed);
        return replayed;
        }
    }

    public void subscribe(String clientId, String channel) {
        List<ClientConnection> connections = registry.byClientId(clientId);
        if (connections.isEmpty()) {
            throw new ClientNotFoundException(clientId);
        }
        connections.forEach(connection -> connection.channels().add(channel));
        log.info("客户端 {} 订阅频道 {}（影响 {} 条连接）", clientId, channel, connections.size());
    }

    public void unsubscribe(String clientId, String channel) {
        List<ClientConnection> connections = registry.byClientId(clientId);
        if (connections.isEmpty()) {
            throw new ClientNotFoundException(clientId);
        }
        connections.forEach(connection -> connection.channels().remove(channel));
        log.info("客户端 {} 退订频道 {}（影响 {} 条连接）", clientId, channel, connections.size());
    }

    /**
     * 主动断开某个客户端的全部连接。
     */
    public int disconnect(String clientId) {
        List<ClientConnection> connections = registry.byClientId(clientId);
        connections.forEach(connection -> close(connection.sessionId()));
        return connections.size();
    }

    /**
     * 心跳：发 SSE 注释行（{@code : keep-alive}）。浏览器不会触发 message 事件，
     * 但代理和负载均衡会因此认为连接还活着，不会按空闲超时掐断。
     *
     * @return 成功心跳的连接数
     */
    public int heartbeat() {
        int alive = 0;
        for (ClientConnection connection : registry.all()) {
            try {
                connection.emitter().send(SseEmitter.event().comment("keep-alive"));
                alive++;
            } catch (IOException | IllegalStateException ex) {
                // 写失败就是连接已死：摘表 + 结束异步请求，两件事都得做
                drop(connection.sessionId(), "heartbeat failed");
                abort(connection, ex);
            }
        }
        return alive;
    }

    private boolean send(ClientConnection connection, SseEvent event) {
        try {
            // 先 id、event，最后 data：字段顺序由调用顺序决定，先声明元信息读起来更接近规范示例
            SseEmitter.SseEventBuilder builder = SseEmitter.event();
            if (event.id() > 0) {
                builder.id(Long.toString(event.id()));
            }
            if (event.type() != null && !event.type().isBlank()) {
                builder.name(event.type());
            }
            builder.data(event.payload(), MediaType.APPLICATION_JSON);
            connection.emitter().send(builder);
            return true;
        } catch (IOException | IllegalStateException ex) {
            log.debug("发送失败，注销连接 sessionId={} 原因={}", connection.sessionId(), ex.getMessage());
            drop(connection.sessionId(), "send failed");
            abort(connection, ex);
            return false;
        }
    }

    /**
     * 写失败后结束这条连接。
     * <p>
     * 只从注册表摘掉是不够的：Servlet 的异步请求还挂在容器里，要等到 {@code timeout} 才回收——
     * 而 {@code timeout=0} 表示永不断开（README 里明确支持这个配置），那种情况下这就是一条永不释放的死连接。
     * {@code completeWithError} 让容器立刻结束它，也顺带触发 {@code onError}。
     */
    private void abort(ClientConnection connection, Exception cause) {
        try {
            connection.emitter().completeWithError(cause);
        } catch (IllegalStateException ex) {
            // 容器已经自己结束了这条请求，属正常竞态
            log.debug("结束连接时状态已失效 sessionId={}", connection.sessionId());
        }
    }

    private void drop(String sessionId, String reason) {
        ClientConnection removed = registry.remove(sessionId);
        if (removed != null) {
            log.info("连接注销 sessionId={} clientId={} 原因={} 剩余={}",
                    sessionId, removed.clientId(), reason, registry.size());
        }
    }

    private void close(String sessionId) {
        registry.bySessionId(sessionId).ifPresent(connection -> {
            registry.remove(sessionId);
            try {
                connection.emitter().complete();
            } catch (IllegalStateException ex) {
                log.debug("关闭连接时状态已失效 sessionId={}", sessionId);
            }
        });
    }

    /**
     * 欢迎事件的数据体。
     */
    public record ConnectedPayload(String sessionId, String clientId, long heartbeatMillis) {
    }

    /**
     * 补发有缺口时的提示。
     *
     * @param requestedFrom   客户端带来的 {@code Last-Event-ID}
     * @param oldestAvailable 缓冲里还能补到的最老事件 id；两者之间的事件已经丢了
     */
    public record ReplayGapPayload(long requestedFrom, long oldestAvailable) {
    }

    /**
     * 发布结果。
     *
     * @param targets   命中的连接数
     * @param delivered 实际送达的连接数（差值是发送失败的，已被注销）
     */
    public record PublishOutcome(SseEvent event, int targets, int delivered) {
    }
}