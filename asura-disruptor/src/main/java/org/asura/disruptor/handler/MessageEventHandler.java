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
        processor.process(event);
    }
}
