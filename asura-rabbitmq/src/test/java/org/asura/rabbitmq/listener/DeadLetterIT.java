package org.asura.rabbitmq.listener;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.asura.rabbitmq.config.RabbitTopology;
import org.asura.rabbitmq.domain.OrderMessage;
import org.asura.rabbitmq.service.OrderService;
import org.asura.rabbitmq.service.ReliablePublisher;
import org.asura.test.Wait;
import org.asura.test.container.AbstractRabbitIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 失败路径：消费者抛异常 → 容器重试 → 重试用尽 → 消息进入死信队列。
 *
 * <p>只测成功路径等于没测消息可靠性。</p>
 */
@SpringBootTest
class DeadLetterIT extends AbstractRabbitIntegrationTest {

    @Autowired
    private ReliablePublisher publisher;

    @Autowired
    private RabbitTemplate rabbitTemplate;

    @Autowired
    private AmqpAdmin amqpAdmin;

    @Autowired
    private OrderService orderService;

    @BeforeEach
    void cleanUp() {
        amqpAdmin.purgeQueue(RabbitTopology.ORDER_QUEUE, true);
        amqpAdmin.purgeQueue(RabbitTopology.ORDER_DLQ, true);
        amqpAdmin.purgeQueue(RabbitTopology.STOCK_RESULT_QUEUE, true);
    }

    @Test
    @DisplayName("消费失败的消息最终进入死信队列，且带 x-death 记录")
    void shouldDeadLetterAfterRetries() {
        publisher.publish(RabbitTopology.ORDER_EXCHANGE, RabbitTopology.ORDER_ROUTING_KEY,
                new OrderMessage("dlq-order", "坏数据", 0, new BigDecimal("1.00")));

        AtomicReference<Message> deadMessage = new AtomicReference<>();
        Wait.until(() -> {
            Message received = rabbitTemplate.receive(RabbitTopology.ORDER_DLQ, 300);
            deadMessage.set(received);
            return received != null;
        }, Duration.ofSeconds(15), "消息没有进入死信队列");

        // x-death 由 broker 写入，能证明它是"被拒绝后死信转投"来的，而不是被正常投递进 DLQ
        List<Map<String, ?>> xDeath = deadMessage.get().getMessageProperties().getXDeathHeader();
        assertThat(xDeath).isNotEmpty();
        Map<String, ?> firstDeath = xDeath.getFirst();
        assertThat(firstDeath.get("reason")).isEqualTo("rejected");
        assertThat(firstDeath.get("queue")).isEqualTo(RabbitTopology.ORDER_QUEUE);

        // 死信里的消息体仍是原始 JSON，能反序列化回业务对象
        Object payload = rabbitTemplate.getMessageConverter().fromMessage(deadMessage.get());
        assertThat(payload).isInstanceOf(OrderMessage.class);
        assertThat(((OrderMessage) payload).orderId()).isEqualTo("dlq-order");
    }

    @Test
    @DisplayName("非法订单走死信，不会产生库存成功结果")
    void shouldNotProduceStockResultForInvalidOrder() {
        publisher.publish(RabbitTopology.ORDER_EXCHANGE, RabbitTopology.ORDER_ROUTING_KEY,
                new OrderMessage("no-order", "坏数据", -1, new BigDecimal("1.00")));

        // 等死信出现，说明消费确实失败并走完了重试
        AtomicReference<Object> dead = new AtomicReference<>();
        Wait.until(() -> {
            Object received = rabbitTemplate.receiveAndConvert(RabbitTopology.ORDER_DLQ, 300);
            dead.set(received);
            return received != null;
        }, Duration.ofSeconds(15), "消息没有进入死信队列");
        assertThat(dead.get()).isInstanceOf(OrderMessage.class);

        // 失败路径不能伪造成功：库存结果队列必须是空的
        assertThat(rabbitTemplate.receiveAndConvert(RabbitTopology.STOCK_RESULT_QUEUE, 300)).isNull();
        assertThat(orderService).isNotNull();
    }
}
