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
     * 调用方应当知道这中间有缺口，响应里用 {@code truncated} 标记。
     */
    public synchronized List<SseEvent> after(long lastEventId) {
        return buffer.stream().filter(event -> event.id() > lastEventId).toList();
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