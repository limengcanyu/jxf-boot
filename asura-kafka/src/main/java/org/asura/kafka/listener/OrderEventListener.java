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
 * 订单事件消费者：扣库存的空位。
 *
 * <p>失败就抛异常，交给 {@link org.springframework.kafka.listener.DefaultErrorHandler} 重试与转死信；
 * 在这里 try-catch 吞掉异常，等于把失败消息 ACK 掉。</p>
 *
 * <p>group id 写死在注解里是给示例看的；同一服务多环境要能区分，生产上从配置取。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderEventListener {

    private final EventTracker tracker;

    @KafkaListener(id = "orderEventsListener", topics = KafkaTopic.ORDER_EVENTS, groupId = "asura-order")
    public void onOrderEvent(OrderEvent event, @Header(KafkaHeaders.RECEIVED_KEY) String key) {
        log.info("收到订单事件: orderId={}, item={}, quantity={}, key={}",
                event.orderId(), event.itemName(), event.quantity(), key);

        if (event.quantity() <= 0) {
            // 故意抛出：走重试与死信，别在这里吞掉
            throw new IllegalArgumentException("订单数量非法: orderId=" + event.orderId());
        }

        // 真实项目在这里扣库存、写流水，并且同样要按 orderId 做幂等（Kafka 是至少一次）
        tracker.recordProcessed(event);
    }
}
