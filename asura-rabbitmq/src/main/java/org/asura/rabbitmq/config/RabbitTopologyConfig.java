package org.asura.rabbitmq.config;

import static org.asura.rabbitmq.config.RabbitTopology.NOTICE_EXCHANGE;
import static org.asura.rabbitmq.config.RabbitTopology.NOTICE_MAIL_QUEUE;
import static org.asura.rabbitmq.config.RabbitTopology.NOTICE_PUSH_QUEUE;
import static org.asura.rabbitmq.config.RabbitTopology.ORDER_DLQ;
import static org.asura.rabbitmq.config.RabbitTopology.ORDER_DLQ_ROUTING_KEY;
import static org.asura.rabbitmq.config.RabbitTopology.ORDER_DLX;
import static org.asura.rabbitmq.config.RabbitTopology.ORDER_EXCHANGE;
import static org.asura.rabbitmq.config.RabbitTopology.ORDER_QUEUE;
import static org.asura.rabbitmq.config.RabbitTopology.ORDER_ROUTING_KEY;
import static org.asura.rabbitmq.config.RabbitTopology.STOCK_EXCHANGE;
import static org.asura.rabbitmq.config.RabbitTopology.STOCK_RESULT_QUEUE;
import static org.asura.rabbitmq.config.RabbitTopology.STOCK_ROUTING_KEY;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.FanoutExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 声明交换机、队列与绑定（应用启动时由 AmqpAdmin 自动创建）。
 *
 * <p>原模块把队列全部声明成 {@code durable=false, autoDelete=true}：broker 重启消息全丢，
 * 最后一个消费者断开队列就被删掉，而且和持久化消息混用没有意义。这里全部 durable、不自动删除。</p>
 */
@Configuration
public class RabbitTopologyConfig {

    @Bean
    public TopicExchange orderExchange() {
        return new TopicExchange(ORDER_EXCHANGE, true, false);
    }

    /** 死信交换机：队列上的消息被拒绝且不重回队列时，broker 会把它转投到这里。 */
    @Bean
    public DirectExchange orderDeadLetterExchange() {
        return new DirectExchange(ORDER_DLX, true, false);
    }

    @Bean
    public Queue orderQueue() {
        return QueueBuilder.durable(ORDER_QUEUE)
                .deadLetterExchange(ORDER_DLX)
                .deadLetterRoutingKey(ORDER_DLQ_ROUTING_KEY)
                .build();
    }

    @Bean
    public Queue orderDeadLetterQueue() {
        return QueueBuilder.durable(ORDER_DLQ).build();
    }

    @Bean
    public Binding orderBinding() {
        return BindingBuilder.bind(orderQueue()).to(orderExchange()).with(ORDER_ROUTING_KEY);
    }

    @Bean
    public Binding orderDeadLetterBinding() {
        return BindingBuilder.bind(orderDeadLetterQueue()).to(orderDeadLetterExchange()).with(ORDER_DLQ_ROUTING_KEY);
    }

    @Bean
    public TopicExchange stockExchange() {
        return new TopicExchange(STOCK_EXCHANGE, true, false);
    }

    @Bean
    public Queue stockResultQueue() {
        return QueueBuilder.durable(STOCK_RESULT_QUEUE).build();
    }

    @Bean
    public Binding stockResultBinding() {
        return BindingBuilder.bind(stockResultQueue()).to(stockExchange()).with(STOCK_ROUTING_KEY);
    }

    @Bean
    public FanoutExchange noticeExchange() {
        return new FanoutExchange(NOTICE_EXCHANGE, true, false);
    }

    @Bean
    public Queue noticeMailQueue() {
        return QueueBuilder.durable(NOTICE_MAIL_QUEUE).build();
    }

    @Bean
    public Queue noticePushQueue() {
        return QueueBuilder.durable(NOTICE_PUSH_QUEUE).build();
    }

    @Bean
    public Binding noticeMailBinding() {
        return BindingBuilder.bind(noticeMailQueue()).to(noticeExchange());
    }

    @Bean
    public Binding noticePushBinding() {
        return BindingBuilder.bind(noticePushQueue()).to(noticeExchange());
    }
}
