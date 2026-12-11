package org.asura.disruptor.service;

import java.util.concurrent.atomic.AtomicLong;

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

    private final RingBuffer<MessageEvent> ringBuffer;
    private final AtomicLong idGenerator = new AtomicLong();

    public MessagePublisher(RingBuffer<MessageEvent> ringBuffer) {
        this.ringBuffer = ringBuffer;
    }

    public long publish(String type, String payload) {
        long id = idGenerator.incrementAndGet();
        long receivedAt = System.currentTimeMillis();

        boolean published = ringBuffer.tryPublishEvent((event, sequence, source) -> {
            event.setId(source.id());
            event.setType(source.type());
            event.setPayload(source.payload());
            event.setReceivedAt(source.receivedAt());
        }, new Outbound(id, type, payload, receivedAt));

        if (!published) {
            log.warn("环形缓冲区已满，拒绝消息 id={} type={}", id, type);
            throw new BufferFullException("Disruptor 缓冲区已满，拒绝消息 type=" + type);
        }
        return id;
    }

    public long remainingCapacity() {
        return ringBuffer.remainingCapacity();
    }

    public int bufferSize() {
        return ringBuffer.getBufferSize();
    }

    private record Outbound(long id, String type, String payload, long receivedAt) {
    }
}