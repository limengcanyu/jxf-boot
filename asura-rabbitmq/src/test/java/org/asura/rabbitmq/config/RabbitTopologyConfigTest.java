package org.asura.rabbitmq.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import org.springframework.amqp.core.Binding;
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

    @Test
    @DisplayName("订单绑定：topic 交换机 + 路由键 order.created 指向业务队列")
    void orderBindingRoutesCreatedEvents() {
        Binding binding = config.orderBinding();

        assertThat(binding.getExchange()).isEqualTo(RabbitTopology.ORDER_EXCHANGE);
        assertThat(binding.getDestination()).isEqualTo(RabbitTopology.ORDER_QUEUE);
        assertThat(binding.getRoutingKey()).isEqualTo(RabbitTopology.ORDER_ROUTING_KEY);
        assertThat(binding.getDestinationType()).isEqualTo(Binding.DestinationType.QUEUE);
    }

    @Test
    @DisplayName("死信绑定：DLX 用死信路由键接到 DLQ，重试耗尽的消息有地方去")
    void deadLetterBindingRoutesToDlq() {
        Binding binding = config.orderDeadLetterBinding();

        assertThat(binding.getExchange()).isEqualTo(RabbitTopology.ORDER_DLX);
        assertThat(binding.getDestination()).isEqualTo(RabbitTopology.ORDER_DLQ);
        assertThat(binding.getRoutingKey()).isEqualTo(RabbitTopology.ORDER_DLQ_ROUTING_KEY);
    }

    @Test
    @DisplayName("库存结果绑定：stock.result 指向库存结果队列")
    void stockResultBindingRoutesToQueue() {
        Binding binding = config.stockResultBinding();

        assertThat(binding.getExchange()).isEqualTo(RabbitTopology.STOCK_EXCHANGE);
        assertThat(binding.getDestination()).isEqualTo(RabbitTopology.STOCK_RESULT_QUEUE);
        assertThat(binding.getRoutingKey()).isEqualTo(RabbitTopology.STOCK_ROUTING_KEY);
    }

    @Test
    @DisplayName("fanout 绑定没有路由键：邮件与推送各收一份")
    void noticeBindingsAreFanoutWithoutRoutingKey() {
        Binding mail = config.noticeMailBinding();
        Binding push = config.noticePushBinding();

        assertThat(mail.getExchange()).isEqualTo(RabbitTopology.NOTICE_EXCHANGE);
        assertThat(mail.getDestination()).isEqualTo(RabbitTopology.NOTICE_MAIL_QUEUE);
        assertThat(mail.getRoutingKey()).isEmpty();
        assertThat(push.getExchange()).isEqualTo(RabbitTopology.NOTICE_EXCHANGE);
        assertThat(push.getDestination()).isEqualTo(RabbitTopology.NOTICE_PUSH_QUEUE);
        assertThat(push.getRoutingKey()).isEmpty();
        assertThat(noticesAreDistinct(mail, push)).isTrue();
    }

    @Test
    @DisplayName("拓扑常量两两不同：复制粘贴改漏一个，两个队列就会抢同一批消息")
    void topologyNamesAreUnique() throws IllegalAccessException {
        List<String> names = new ArrayList<>();
        for (Field field : RabbitTopology.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.getType() == String.class) {
                names.add((String) field.get(null));
            }
        }

        assertThat(names).as("订单/库存/通知三套，共 12 个名字").hasSize(12);
        assertThat(names).doesNotHaveDuplicates();
        assertThat(names).allSatisfy(name -> assertThat(name).isNotBlank());
    }

    private static boolean noticesAreDistinct(Binding mail, Binding push) {
        return !mail.getDestination().equals(push.getDestination());
    }
}