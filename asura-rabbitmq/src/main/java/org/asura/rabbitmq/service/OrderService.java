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
import org.asura.rabbitmq.service.exception.OrderNotFoundException;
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

        publisher.publish(RabbitTopology.ORDER_EXCHANGE, RabbitTopology.ORDER_ROUTING_KEY,
                new OrderMessage(order.id(), itemName, quantity, amount));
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

    public void markStockConfirmed(String orderId) {
        orders.computeIfPresent(orderId, (id, order) -> order.withStatus(OrderStatus.STOCK_CONFIRMED));
        log.info("订单库存已确认: id={}", orderId);
    }

    public void markStockFailed(String orderId) {
        orders.computeIfPresent(orderId, (id, order) -> order.withStatus(OrderStatus.STOCK_FAILED));
        log.warn("订单库存处理失败: id={}", orderId);
    }

    /** 仅测试与演示用：清空内存数据。 */
    public void clear() {
        orders.clear();
    }
}
