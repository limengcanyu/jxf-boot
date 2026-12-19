package org.asura.disruptor.handler;

import com.lmax.disruptor.EventHandler;
import lombok.extern.slf4j.Slf4j;
import org.asura.disruptor.event.MessageEvent;
import org.springframework.stereotype.Component;

/**
 * 消费者。异常不在这里吞：抛给 LoggingExceptionHandler 统一记录，
 * 这样不会因为一条坏消息让整个处理器线程静默退出。
 */
@Slf4j
@Component
public class MessageEventHandler implements EventHandler<MessageEvent> {

    private final MessageProcessor processor;

    public MessageEventHandler(MessageProcessor processor) {
        this.processor = processor;
    }

    @Override
    public void onEvent(MessageEvent event, long sequence, boolean endOfBatch) {
        if (log.isTraceEnabled()) {
            log.trace("处理 sequence={} endOfBatch={}", sequence, endOfBatch);
        }
        try {
            processor.process(event);
        } finally {
            // 环里的对象是复用的，消费完必须把 payload 的引用放掉：不放的话每个槽会一直
            // 持有它最后一条消息的 payload，默认 1024 个槽 × 单条 1MB 就是 1GB，且消费完、
            // full GC 之后依然活着（实测发 100 条 1MB 消息，消费完 GC，仍有约 100MB byte[] 存活）。
            // 只清 payload、不调 reset()：process 抛异常时 LoggingExceptionHandler 还要拿
            // id/type 写日志，reset() 会把它们抹成 0/null，坏消息的日志就查不出是哪条了。
            event.setPayload(null);
        }
    }
}
