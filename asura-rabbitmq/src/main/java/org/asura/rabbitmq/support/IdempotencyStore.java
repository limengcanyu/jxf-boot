package org.asura.rabbitmq.support;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Component;

/**
 * 消费幂等：同一个 messageId 只"成功处理"一次。
 *
 * <p>RabbitMQ 至少投递一次（网络抖动、消费者未 ack 就断开都会重投），所以"消息只来一次"是幻想，
 * 消费逻辑必须幂等。</p>
 *
 * <p><b>关键：先查后写，成功才记。</b>如果一进来就把 messageId 标成已处理，那么业务处理抛异常、
 * 容器重试时会被自己当成"重复消息"直接 ack —— 消息既没处理成功，也不会重试进死信队列，
 * 等于静默丢失。这里刻意拆成 {@link #isProcessed} 与 {@link #markProcessed} 两步。</p>
 *
 * <p>内存实现只适合单实例演示；生产用 Redis {@code SET key NX EX}（见 asura-redis 模块）
 * 或数据库唯一约束，否则多实例、重启都会失效。要做到"业务落库与去重标记原子"，必须把去重记录
 * 放进同一个本地事务。</p>
 */
@Component
public class IdempotencyStore {

    private static final Duration TTL = Duration.ofHours(24);

    private final Map<String, Instant> processed = new ConcurrentHashMap<>();
    private final AtomicLong lastPurge = new AtomicLong(System.currentTimeMillis());

    /**
     * 是否已经成功处理过。没有 messageId 时一律返回 false（即照常处理），避免因缺少标识而丢消息。
     */
    public boolean isProcessed(String messageId) {
        if (isBlank(messageId)) {
            return false;
        }
        purgeIfNeeded();
        Instant at = processed.get(messageId);
        return at != null && at.isAfter(Instant.now().minus(TTL));
    }

    /** 业务处理成功后调用。失败路径不要调用，否则重试会被误判为重复。 */
    public void markProcessed(String messageId) {
        if (isBlank(messageId)) {
            return;
        }
        processed.put(messageId, Instant.now());
    }

    private static boolean isBlank(String messageId) {
        return messageId == null || messageId.isBlank();
    }

    /** 简单清理，避免内存无限增长。 */
    private void purgeIfNeeded() {
        long now = System.currentTimeMillis();
        long last = lastPurge.get();
        if (now - last < Duration.ofMinutes(10).toMillis() || !lastPurge.compareAndSet(last, now)) {
            return;
        }
        Instant deadline = Instant.now().minus(TTL);
        processed.entrySet().removeIf(entry -> entry.getValue().isBefore(deadline));
    }

    int size() {
        return processed.size();
    }
}
