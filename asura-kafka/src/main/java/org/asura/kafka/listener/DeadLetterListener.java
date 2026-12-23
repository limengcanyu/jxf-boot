package org.asura.kafka.listener;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.asura.kafka.config.KafkaTopic;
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
        groupId = "asura-order-dlt", concurrency = "1",
        // 必须用 DLT 专用工厂：这里按原始字符串读，不挂 JsonDeserializer。
        // 坏报文在死信 topic 上再解析失败一次，就会被 recoverer 转投到 "-dlt-dlt"，无限加后缀。
        containerFactory = "dltContainerFactory")
    public void onDeadLetter(ConsumerRecord<String, String> record,
                             // 转移时 header 会被加上 kafka_dlt- 前缀，用 DLT_EXCEPTION_MESSAGE 才是对的；
                             // 写成 EXCEPTION_MESSAGE 永远拿到 null，排查时看不到原因
                             @Header(name = KafkaHeaders.DLT_EXCEPTION_MESSAGE, required = false) String reason) {
        log.error("订单事件进入死信: key={}, reason={}, payload={}", record.key(), reason, record.value());
        tracker.recordDeadLetter(record.key(), record.value(), reason == null ? "unknown" : reason);
    }
}
