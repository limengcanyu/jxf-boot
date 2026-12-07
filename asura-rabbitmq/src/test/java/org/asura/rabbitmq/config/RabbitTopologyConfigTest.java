package org.asura.rabbitmq.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Exchange;
import org.springframework.amqp.core.Queue;

/**
 * 纯单元测试：拓扑声明的关键属性，不需要 broker。
 */
class RabbitTopologyConfigTest {

    private final RabbitTopologyConfig config = new RabbitTopologyConfig();

    @Test
    @DisplayName("业务队列必须持久化且不自动删除")
    void queuesShouldBeDurable() {
        assertThat(config.orderQueue().isDurable()).isTrue();
        assertThat(config.orderQueue().isAutoDelete()).isFalse();
        assertThat(config.orderQueue().isExclusive()).isFalse();

        assertThat(config.stockResultQueue().isDurable()).isTrue();
        assertThat(config.noticeMailQueue().isDurable()).isTrue();
    }

    @Test
    @DisplayName("订单队列绑定了死信交换机与死信路由键")
    void orderQueueShouldDeclareDeadLetter() {
        Queue queue = config.orderQueue();

        assertThat(queue.getArguments())
                .containsEntry("x-dead-letter-exchange", RabbitTopology.ORDER_DLX)
                .containsEntry("x-dead-letter-routing-key", RabbitTopology.ORDER_DLQ_ROUTING_KEY);
    }

    @Test
    @DisplayName("交换机持久化，且 fanout 不因无绑定而自动删除")
    void exchangesShouldBeDurable() {
        assertThat(config.orderExchange().isDurable()).isTrue();
        assertThat(config.orderExchange().isAutoDelete()).isFalse();
        assertThat(config.noticeExchange().isDurable()).isTrue();
        assertThat(((Exchange) config.noticeExchange()).isAutoDelete()).isFalse();
    }
}
