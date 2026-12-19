package org.asura.disruptor.handler;

import lombok.extern.slf4j.Slf4j;
import org.asura.disruptor.event.MessageEvent;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicLong;

/**
 * 真正的业务处理。故意保持轻量：Disruptor 的消费线程是单线程串行，里面不能有阻塞调用。
 * 需要调下游时，在这里再转异步或批量提交。
 */
@Slf4j
@Component
public class MessageProcessor {

    private final AtomicLong processed = new AtomicLong();
    private final AtomicLong failed = new AtomicLong();

    public void process(MessageEvent event) {
        if ("fail".equals(event.getType())) {
            failed.incrementAndGet();
            throw new IllegalStateException("演示用：消费失败 type=fail, id=" + event.getId());
        }
        processed.incrementAndGet();
        if (log.isDebugEnabled()) {
            log.debug("消费消息 id={} type={} payload={}", event.getId(), event.getType(), event.getPayload());
        }
    }

    public long processedCount() {
        return processed.get();
    }

    public long failedCount() {
        return failed.get();
    }
}
