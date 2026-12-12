package org.asura.kafka.listener;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.asura.kafka.config.KafkaTopic;
import org.asura.kafka.domain.OrderEvent;
import org.asura.kafka.service.EventTracker;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

/**
 * 死信消费者：只记录与告警，不"自动重放"。
 *
 * <p>死信自动重放很容易变成死循环（数据本身有问题，重放多少次都失败）。
 * 正确做法是有人看、有人修数据、再手工重放。这里把失败原因落进 {@link EventTracker}，
 * 接口能查出来，测试也能断言。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DeadLetterListener {

    private final EventTracker tracker;

    @KafkaListener(id = "deadLetterListener", topics = KafkaTopic.ORDER_EVENTS_DLT,
        groupId = "asura-order-dlt", concurrency = "1")
    public void onDeadLetter(OrderEvent event,
                             // 转移时 header 会被加上 kafka_dlt- 前缀，用 DLT_EXCEPTION_MESSAGE 才是对的；
                             // 写成 EXCEPTION_MESSAGE 永远拿到 null，排查时看不到原因
                             @Header(name = KafkaHeaders.DLT_EXCEPTION_MESSAGE, required = false) String reason) {
        log.error("订单事件进入死信: orderId={}, reason={}", event.orderId(), reason);
        tracker.recordDeadLetter(event, reason == null ? "unknown" : reason);
    }
}
