package org.asura.disruptor.event;

import com.lmax.disruptor.EventFactory;

/**
 * 预分配事件对象，消费过程中不再 new，避免 GC 抖动。
 */
public class MessageEventFactory implements EventFactory<MessageEvent> {

    @Override
    public MessageEvent newInstance() {
        return new MessageEvent();
    }
}
