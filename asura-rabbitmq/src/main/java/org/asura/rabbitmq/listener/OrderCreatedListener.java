package org.asura.rabbitmq.listener;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.asura.rabbitmq.config.RabbitTopology;
import org.asura.rabbitmq.domain.OrderMessage;
import org.asura.rabbitmq.domain.StockResult;
import org.asura.rabbitmq.service.ReliablePublisher;
import org.asura.rabbitmq.service.IdempotencyStore;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

/**
 * 库存服务：消费订单创建事件，扣减库存后把结果发到库存结果交换机。
 *
 * <p>失败处理：抛异常 → 容器按 {@code listener.simple.retry} 重试 → 重试用尽后拒绝且不重回队列
 * → 由于队列配置了死信交换机，消息进入 DLQ。所以监听器里不要 try-catch 吞掉业务失败。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderCreatedListener {

    private final ReliablePublisher publisher;
    private final IdempotencyStore idempotencyStore;

    @RabbitListener(queues = RabbitTopology.ORDER_QUEUE)
    public void onOrderCreated(OrderMessage message,
            @Header(name = AmqpHeaders.MESSAGE_ID, required = false) String messageId) {
        // required = false：messageId 是"我们自己发的消息"才有的头。别的系统直接投的、
        // 运维用 shovel 搬回来的消息都没有它，设成必填会在参数解析阶段就抛
        // "Required header 'message_id' not present"，重试两次后进死信——
        // 一条完全合法的消息被判失败，而 IdempotencyStore 对空 id 的约定本是"照常处理"。
        if (idempotencyStore.isProcessed(messageId)) {
            log.info("重复投递，跳过: messageId={}, orderId={}", messageId, message.orderId());
            return;
        }

        log.info("收到订单事件: orderId={}, item={}, quantity={}",
                message.orderId(), message.itemName(), message.quantity());

        if (message.quantity() <= 0) {
            // 故意抛出：交给重试与死信队列处理，而不是在这里吞掉
            throw new IllegalArgumentException("订单数量非法: " + message);
        }

        // 真实项目在这里调用库存服务或执行 UPDATE stock SET ... WHERE ...
        publisher.publish(RabbitTopology.STOCK_EXCHANGE, RabbitTopology.STOCK_ROUTING_KEY,
                new StockResult(message.orderId(), true, "库存扣减成功"));
        // 处理成功了才记，失败抛异常时保持"未处理"，重试才能正常重跑
        idempotencyStore.markProcessed(messageId);
    }
}
