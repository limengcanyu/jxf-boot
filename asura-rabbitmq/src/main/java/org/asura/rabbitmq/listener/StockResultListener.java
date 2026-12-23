package org.asura.rabbitmq.listener;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.asura.rabbitmq.config.RabbitTopology;
import org.asura.rabbitmq.domain.StockResult;
import org.asura.rabbitmq.service.OrderService;
import org.asura.rabbitmq.service.IdempotencyStore;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

/**
 * 订单服务：消费库存结果，推进订单状态。
 *
 * <p>这就是"消息驱动"的基本闭环：订单 → 库存 → 结果 → 订单状态，每一步都通过 broker 解耦。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StockResultListener {

    private final OrderService orderService;
    private final IdempotencyStore idempotencyStore;

    @RabbitListener(queues = RabbitTopology.STOCK_RESULT_QUEUE)
    public void onStockResult(StockResult result,
            @Header(name = AmqpHeaders.MESSAGE_ID, required = false) String messageId) {
        // 同 OrderCreatedListener：messageId 可以为空，缺了它不该让消息进死信
        if (idempotencyStore.isProcessed(messageId)) {
            log.info("重复投递，跳过: messageId={}", messageId);
            return;
        }
        boolean applied = result.success()
                ? orderService.markStockConfirmed(result.orderId())
                : orderService.markStockFailed(result.orderId());
        if (!applied) {
            // 订单不在了（实例重启丢了内存、消息比落库先到）：原来这里照打"已确认"，日志与事实相反
            log.warn("库存结果没有对应订单，状态未推进: orderId={}, messageId={}", result.orderId(), messageId);
        }
        // 处理成功了才记；抛异常的分支不会走到这里
        idempotencyStore.markProcessed(messageId);
    }
}
