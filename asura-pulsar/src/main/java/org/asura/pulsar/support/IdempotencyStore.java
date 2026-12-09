package org.asura.pulsar.support;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 按 (业务键, 序号) 做幂等。Pulsar 是至少一次投递：消费者重启、重投、负确认都会让同一条消息再来一遍，
 * 不做幂等就会重复扣款。
 *
 * <p>用"已接受的最大序号"而不是"记录每个已处理的序号"，是因为事件序号在同一订单内单调递增：
 * 只要来的序号不大于已接受的最大值，要么是重复投递，要么是迟到乱序，两种都应该丢弃。
 * 相比维护一个不断增长的 id 集合，这里的内存占用是 O(订单数)。</p>
 *
 * <p>生产实现应该换成带唯一索引的持久化表（如 {@code (order_id, sequence)} 唯一约束）
 * 或 Redis {@code SETNX}——进程内 Map 重启即失效，只适合演示与单实例场景。</p>
 */
public final class IdempotencyStore {

    private final Map<String, Integer> maxAcceptedSequence = new ConcurrentHashMap<>();
    private final AtomicInteger accepted = new AtomicInteger();
    private final AtomicInteger dropped = new AtomicInteger();

    /**
     * 尝试接受一个事件。
     *
     * @return {@code true} 表示首次见到且序号推进，调用方应继续处理；
     *         {@code false} 表示重复或迟到，调用方应直接 ack 丢弃
     */
    public boolean accept(String key, int sequence) {
        AtomicBoolean advanced = new AtomicBoolean(false);
        maxAcceptedSequence.compute(key, (ignored, previous) -> {
            if (previous != null && sequence <= previous) {
                return previous;
            }
            advanced.set(true);
            return sequence;
        });
        if (advanced.get()) {
            accepted.incrementAndGet();
            return true;
        }
        dropped.incrementAndGet();
        return false;
    }

    /**
     * 已接受的最大序号，没收到过返回 0。
     */
    public int lastAcceptedSequence(String key) {
        return maxAcceptedSequence.getOrDefault(key, 0);
    }

    /**
     * 通过幂等检查并继续处理的事件数。
     */
    public int acceptedCount() {
        return accepted.get();
    }

    /**
     * 因重复或迟到被丢弃的事件数。
     */
    public int droppedCount() {
        return dropped.get();
    }

    public void clear() {
        maxAcceptedSequence.clear();
        accepted.set(0);
        dropped.set(0);
    }
}