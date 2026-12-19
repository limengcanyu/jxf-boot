package org.asura.sse.connection;

import org.asura.sse.config.SseProperties;
import org.asura.sse.domain.SseEvent;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * 事件回放缓冲。
 * <p>
 * SSE 天然会断线（网络切换、页面切后台被系统回收），浏览器的 {@code EventSource} 会自动重连，
 * 并在 {@code Last-Event-ID} 头里带上最后收到的事件 id。服务端只有保留了"最近一段事件"，
 * 才能把断线期间漏掉的补上；否则只能整页刷新。
 * <p>
 * 容量有界是有意的：这是"尽力而为"的补发，不是消息队列。要严不丢，得让事件先落库/进 MQ，
 * 连接只做"通知"，客户端凭 id 回查。
 */
@Component
public class EventReplayBuffer {

    private final int capacity;
    private final Deque<SseEvent> buffer = new ArrayDeque<>();
    private long sequence;

    public EventReplayBuffer(SseProperties properties) {
        this.capacity = properties.replayBufferSize();
    }

    /**
     * 分配序号并入缓冲。序号与入缓冲在同一把锁里，避免"发出去了但没进缓冲"的空档。
     */
    public synchronized SseEvent next(String channel, String type, Object payload) {
        SseEvent event = new SseEvent(++sequence, channel, type, payload, java.time.Instant.now());
        buffer.addLast(event);
        while (buffer.size() > capacity) {
            buffer.removeFirst();
        }
        return event;
    }

    /**
     * 取 {@code lastEventId} 之后的事件（不含）。id 小于当前缓冲最老的一条时，只能返回现有全部——
     * 调用方应当先用 {@link #hasGap(long)} 判断缺口，缺了就在补发前发一条"缺口"提示，
     * 让客户端知道要全量刷新，而不是以为补齐了。
     */
    public synchronized List<SseEvent> after(long lastEventId) {
        return buffer.stream().filter(event -> event.id() > lastEventId).toList();
    }

    /** 缓冲里最老的事件 id，空缓冲返回 0。 */
    public synchronized long firstId() {
        return buffer.isEmpty() ? 0L : buffer.getFirst().id();
    }

    /**
     * 客户端要的下一条（{@code lastEventId + 1}）是否已经被淘汰。
     * <p>
     * 首次连接（{@code lastEventId <= 0}）或缓冲为空时都没有"缺口"可言：
     * 前者本来就不要补发，后者没有可补的，也不该谎报丢失。
     */
    public synchronized boolean hasGap(long lastEventId) {
        if (lastEventId <= 0 || buffer.isEmpty()) {
            return false;
        }
        return lastEventId < buffer.getFirst().id() - 1;
    }

    /**
     * 客户端带来的 id 比本实例产生过的最大序号还大：这个序号不是本实例发出的。
     * <p>
     * 两种常见来源：服务重启后序号从 1 重新开始（客户端还揣着上一轮的 99），或者多实例部署下
     * 客户端先连 A 节点、重连落到 B 节点。这时 {@link #after(long)} 会返回空，"补发 0 条"看起来
     * 像"你没漏"，客户端于是继续用一个本实例永远不会达到的 id 当水位线——静默错下去。
     * 必须和 {@link #hasGap(long)} 一样，先明确告诉客户端"你手上的位置我这儿没有"。
     */
    public synchronized boolean isAhead(long lastEventId) {
        return lastEventId > sequence;
    }

    public synchronized int size() {
        return buffer.size();
    }

    public synchronized long currentSequence() {
        return sequence;
    }

    public synchronized void clear() {
        buffer.clear();
        sequence = 0;
    }
}