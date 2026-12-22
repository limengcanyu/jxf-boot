package org.asura.rabbitmq.service;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.asura.rabbitmq.config.RabbitTopology;
import org.asura.rabbitmq.domain.Order;
import org.asura.rabbitmq.domain.OrderMessage;
import org.asura.rabbitmq.domain.OrderStatus;
import org.asura.rabbitmq.exception.OrderNotFoundException;
import org.springframework.stereotype.Service;

/**
 * 订单服务：落库（示例用内存）+ 发送订单创建事件。
 *
 * <p>注意顺序：先落库再发消息。反过来一旦发送成功而落库失败，库存扣了却查不到订单。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService {

    private final Map<String, Order> orders = new ConcurrentHashMap<>();
    private final ReliablePublisher publisher;

    public Order create(String itemName, int quantity, BigDecimal amount) {
        Order order = new Order(UUID.randomUUID().toString(), itemName, quantity, amount, OrderStatus.CREATED);
        orders.put(order.id(), order);

        try {
            publisher.publish(RabbitTopology.ORDER_EXCHANGE, RabbitTopology.ORDER_ROUTING_KEY,
                    new OrderMessage(order.id(), itemName, quantity, amount));
        } catch (RuntimeException e) {
            // 发不出去就等于业务没有真正推进：接口返回 503 又没把 id 交给调用方，
            // 留在内存里的这张单永远停在 CREATED、没人会去推进，重试还会再落一张新单。
            // 生产环境用本地消息表（Outbox）+ 补偿任务重发，这里内存实现直接撤回。
            orders.remove(order.id());
            log.warn("订单发送失败，已回滚: id={}, reason={}", order.id(), e.getMessage());
            throw e;
        }
        log.info("订单已创建: id={}, item={}, quantity={}", order.id(), itemName, quantity);
        return order;
    }

    public Order require(String orderId) {
        Order order = orders.get(orderId);
        if (order == null) {
            throw new OrderNotFoundException(orderId);
        }
        return order;
    }

    /**
     * 推进到"库存已确认"。
     *
     * @return 是否真的改到了订单；{@code false} 表示订单不在了（消息早于落库 / 实例重启丢了内存），
     *         调用方要打 WARN 而不是照常打"已确认"
     */
    public boolean markStockConfirmed(String orderId) {
        if (orders.computeIfPresent(orderId, (id, order) -> order.withStatus(OrderStatus.STOCK_CONFIRMED)) == null) {
            return false;
        }
        log.info("订单库存已确认: id={}", orderId);
        return true;
    }

    /**
     * 推进到"库存处理失败"。
     *
     * @return 是否真的改到了订单，语义同 {@link #markStockConfirmed(String)}
     */
    public boolean markStockFailed(String orderId) {
        if (orders.computeIfPresent(orderId, (id, order) -> order.withStatus(OrderStatus.STOCK_FAILED)) == null) {
            return false;
        }
        log.warn("订单库存处理失败: id={}", orderId);
        return true;
    }

    /** 仅测试与演示用：清空内存数据。 */
    public void clear() {
        orders.clear();
    }
}
