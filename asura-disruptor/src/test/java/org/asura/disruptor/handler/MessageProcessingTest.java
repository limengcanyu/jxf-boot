package org.asura.disruptor.handler;

import org.asura.disruptor.event.MessageEvent;
import org.asura.disruptor.event.MessageEventFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 事件对象复用与消费失败的行为。
 */
class MessageProcessingTest {

    @Test
    @DisplayName("工厂每次给空事件，reset 能清掉上一轮的数据")
    void factoryAndReset() {
        MessageEventFactory factory = new MessageEventFactory();
        MessageEvent event = factory.newInstance();
        event.setId(1L);
        event.setType("order");
        event.setPayload("{}");
        event.setReceivedAt(123L);

        event.reset();

        assertThat(event.getId()).isZero();
        assertThat(event.getType()).isNull();
        assertThat(event.getPayload()).isNull();
        assertThat(event.getReceivedAt()).isZero();
    }

    @Test
    @DisplayName("正常消息计入 processed")
    void countsProcessed() {
        MessageProcessor processor = new MessageProcessor();
        MessageEventHandler handler = new MessageEventHandler(processor);
        MessageEvent event = new MessageEvent();
        event.setId(7L);
        event.setType("order");

        handler.onEvent(event, 0, false);

        assertThat(processor.processedCount()).isEqualTo(1);
        assertThat(processor.failedCount()).isZero();
    }

    @Test
    @DisplayName("type=fail 抛异常并计入 failed，由 ExceptionHandler 记录")
    void failsAndCounts() {
        MessageProcessor processor = new MessageProcessor();
        MessageEventHandler handler = new MessageEventHandler(processor);
        MessageEvent event = new MessageEvent();
        event.setId(8L);
        event.setType("fail");

        assertThatThrownBy(() -> handler.onEvent(event, 1, false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("消费失败");
        assertThat(processor.failedCount()).isEqualTo(1);
        assertThat(processor.processedCount()).isZero();
    }
}
