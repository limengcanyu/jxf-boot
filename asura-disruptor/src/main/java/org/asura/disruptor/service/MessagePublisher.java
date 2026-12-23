package org.asura.disruptor.service;

import java.util.concurrent.atomic.AtomicLong;

import com.lmax.disruptor.InsufficientCapacityException;
import com.lmax.disruptor.RingBuffer;
import lombok.extern.slf4j.Slf4j;
import org.asura.disruptor.event.MessageEvent;
import org.asura.disruptor.exception.BufferFullException;
import org.springframework.stereotype.Service;

/**
 * 消息发布入口。
 *
 * <p>用 {@code tryPublishEvent} 而不是 {@code next()}：{@code next()} 在环满时会一直自旋等待，
 * 请求线程被拖住，QPS 一高就把 Tomcat 线程池耗尽。满了直接拒绝，让调用方决定重试还是降级。
 */
@Slf4j
@Service
public class MessagePublisher {

    /**
     * 单条 payload 上限 64KB。
     *
     * <p>环是"提前分配好、对象复用"的结构，但复用只省了对象头，<b>不限制引用指向多大的对象</b>：
     * 每个槽会一直持有它最后一条消息的 payload，直到被下一条覆盖。不设上限时，堆的上限就是
     * {@code bufferSize × 单条大小}——默认 1024 个槽，配一条 5MB 的 payload 就是 5GB，
     * 实测这样的请求会直接拿到 202 被接收。64KB × 1024 ≈ 64MB，是可控的量级。
     */
    public static final int MAX_PAYLOAD_LENGTH = 64 * 1024;

    /** type 会进日志、进拒绝消息，同样不能无限长 */
    public static final int MAX_TYPE_LENGTH = 64;

    private final RingBuffer<MessageEvent> ringBuffer;
    private final AtomicLong idGenerator = new AtomicLong();

    public MessagePublisher(RingBuffer<MessageEvent> ringBuffer) {
        this.ringBuffer = ringBuffer;
    }

    public long publish(String type, String payload) {
        // 校验必须在取 id 之前：被拒绝的请求不该消耗一个 id，否则 id 会跳号
        validateLength(type, payload);
        long receivedAt = System.currentTimeMillis();

        // 先用 tryNext() 抢一个槽位，抢到了才取 id。
        // 用 tryPublishEvent 的话 id 必须在 translator 里赋值，只能提前 incrementAndGet()——
        // 环满被拒的那一次就把 id 用掉了，成功的那条 id 比上一条大 2，日志里看着像丢了一条。
        // tryNext() 失败时什么都没占，id 也一个没用。
        long sequence;
        try {
            sequence = ringBuffer.tryNext();
        } catch (InsufficientCapacityException e) {
            log.warn("环形缓冲区已满，拒绝消息 type={}", type);
            throw new BufferFullException("Disruptor 缓冲区已满，拒绝消息 type=" + type, e);
        }

        long id = idGenerator.incrementAndGet();
        try {
            MessageEvent event = ringBuffer.get(sequence);
            event.setId(id);
            event.setType(type);
            event.setPayload(payload);
            event.setReceivedAt(receivedAt);
        } finally {
            // 中途抛异常也必须 publish：槽位已经占住，不 publish 会卡死后续所有生产者
            ringBuffer.publish(sequence);
        }
        return id;
    }

    public long remainingCapacity() {
        return ringBuffer.remainingCapacity();
    }

    public int bufferSize() {
        return ringBuffer.getBufferSize();
    }

    private void validateLength(String type, String payload) {
        if (type == null || type.isBlank()) {
            // controller 也判了空，但这里是唯一入环口：绕过 HTTP 直接调 service 的路径（比如本地转发、
            // 定时任务）同样要挡住，否则消费端会出现一条无类型消息，fail 判定也失效
            throw new IllegalArgumentException("type 不能为空");
        }
        if (type.length() > MAX_TYPE_LENGTH) {
            throw new IllegalArgumentException(
                    "type 过长，最多 " + MAX_TYPE_LENGTH + " 个字符，当前=" + type.length());
        }
        if (payload != null && payload.length() > MAX_PAYLOAD_LENGTH) {
            throw new IllegalArgumentException(
                    "payload 过长，最多 " + MAX_PAYLOAD_LENGTH + " 个字符，当前=" + payload.length());
        }
    }
}