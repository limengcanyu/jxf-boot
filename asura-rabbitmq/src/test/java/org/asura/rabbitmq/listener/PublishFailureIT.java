package org.asura.rabbitmq.listener;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.asura.rabbitmq.config.RabbitTopology;
import org.asura.rabbitmq.domain.OrderMessage;
import org.asura.rabbitmq.service.exception.MessageNotRoutableException;
import org.asura.rabbitmq.service.exception.MessagePublishException;
import org.asura.rabbitmq.service.ReliablePublisher;
import org.asura.test.container.AbstractRabbitIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 发送侧失败路径：路由不到、交换机不存在，都必须抛异常而不是静默丢消息。
 */
@SpringBootTest
class PublishFailureIT extends AbstractRabbitIntegrationTest {

    @Autowired
    private ReliablePublisher publisher;

    @Test
    @DisplayName("路由键没有匹配队列时抛 MessageNotRoutableException")
    void shouldFailWhenNotRoutable() {
        OrderMessage message = new OrderMessage("unroutable", "测试", 1, new BigDecimal("1.00"));

        assertThatThrownBy(() -> publisher.publish(RabbitTopology.ORDER_EXCHANGE, "no.such.key", message))
                .isInstanceOf(MessageNotRoutableException.class)
                .hasMessageContaining("no.such.key");
    }

    @Test
    @DisplayName("交换机不存在时抛 MessagePublishException")
    void shouldFailWhenExchangeMissing() {
        OrderMessage message = new OrderMessage("missing-exchange", "测试", 1, new BigDecimal("1.00"));

        assertThatThrownBy(() -> publisher.publish("not.exist.exchange", "any", message))
                .isInstanceOf(MessagePublishException.class);
    }
}
