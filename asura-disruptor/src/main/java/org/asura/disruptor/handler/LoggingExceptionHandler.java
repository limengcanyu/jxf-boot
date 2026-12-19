package org.asura.disruptor.handler;

import com.lmax.disruptor.ExceptionHandler;
import lombok.extern.slf4j.Slf4j;
import org.asura.disruptor.event.MessageEvent;

/**
 * 消费异常只记录、不中断处理链。
 *
 * Disruptor 默认的 FatalExceptionHandler 会重新抛出，导致该消费者的处理线程直接停掉，
 * 后续消息全部堆积。多数业务场景希望"跳过坏消息、继续消费"。
 */
@Slf4j
public class LoggingExceptionHandler implements ExceptionHandler<MessageEvent> {

    @Override
    public void handleEventException(Throwable ex, long sequence, MessageEvent event) {
        log.error("消费消息失败 sequence={} id={} type={}", sequence, event.getId(), event.getType(), ex);
    }

    @Override
    public void handleOnStartException(Throwable ex) {
        log.error("Disruptor 消费者启动失败", ex);
    }

    @Override
    public void handleOnShutdownException(Throwable ex) {
        log.error("Disruptor 消费者停止失败", ex);
    }
}
