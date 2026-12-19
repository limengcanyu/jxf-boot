package org.asura.rabbitmq.listener;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;
import org.asura.rabbitmq.config.RabbitTopology;
import org.asura.rabbitmq.domain.Order;
import org.asura.rabbitmq.domain.OrderStatus;
import org.asura.rabbitmq.service.OrderService;
import org.asura.test.Wait;
import org.asura.test.container.AbstractRabbitIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 端到端流程：下单 → 订单事件 → 库存扣减 → 库存结果 → 订单状态推进。
 *
 * <p>验证的是异步最终一致，所以用轮询等待而不是 {@code Thread.sleep} 固定时长——
 * 后者既慢又不稳定。</p>
 */
@SpringBootTest
class OrderFlowIT extends AbstractRabbitIntegrationTest {

    @Autowired
    private OrderService orderService;

    @Autowired
    private AmqpAdmin amqpAdmin;

    @BeforeEach
    void cleanUp() {
        orderService.clear();
        amqpAdmin.purgeQueue(RabbitTopology.ORDER_QUEUE, true);
        amqpAdmin.purgeQueue(RabbitTopology.STOCK_RESULT_QUEUE, true);
        amqpAdmin.purgeQueue(RabbitTopology.ORDER_DLQ, true);
    }

    @Test
    @DisplayName("下单后订单状态最终变为 STOCK_CONFIRMED")
    void shouldConfirmStockThroughTwoHops() {
        Order order = orderService.create("机械键盘", 2, new BigDecimal("399.00"));

        assertThat(order.status()).isEqualTo(OrderStatus.CREATED);

        Wait.until(() -> orderService.require(order.id()).status() == OrderStatus.STOCK_CONFIRMED,
                Duration.ofSeconds(10), "订单状态未推进到 STOCK_CONFIRMED");
    }

    @Test
    @DisplayName("消息体以 JSON 传输，消费端能直接拿到对象")
    void shouldConsumeJsonPayload() {
        Order order = orderService.create("显示器", 1, new BigDecimal("1299.00"));

        Wait.until(() -> orderService.require(order.id()).status() == OrderStatus.STOCK_CONFIRMED,
                Duration.ofSeconds(10), "JSON 消息未被正确反序列化或流程未完成");
    }
}
