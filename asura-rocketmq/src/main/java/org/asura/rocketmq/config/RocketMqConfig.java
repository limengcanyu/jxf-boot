package org.asura.rocketmq.config;

import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.exception.MQClientException;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.asura.rocketmq.listener.ParcelAlertListener;
import org.asura.rocketmq.listener.ParcelTraceListener;
import org.asura.rocketmq.MessageTags;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 手工装配 RocketMQ 客户端。
 *
 * <p>没用 <code>rocketmq-spring-boot-starter</code>：2.x 的自动配置还写在
 * {@code META-INF/spring.factories} 里，Boot 4 只认
 * {@code META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports}，
 * 拿过来反而是「依赖在、Bean 不在」的排查陷阱。裸客户端加两个 {@code @Bean} 更直白。</p>
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(RocketMqProperties.class)
public class RocketMqConfig {

    private static final Logger log = LoggerFactory.getLogger(RocketMqConfig.class);

    /**
     * 生产者。{@code destroyMethod = "shutdown"} 保证关闭时把连接和线程池一起收掉，
     * 否则集成测试跑完 JVM 退不干净。
     */
    @Bean(destroyMethod = "shutdown")
    DefaultMQProducer parcelProducer(RocketMqProperties properties) throws MQClientException {
        DefaultMQProducer producer = new DefaultMQProducer(properties.producerGroup());
        producer.setNamesrvAddr(properties.namesrvAddr());
        producer.setSendMsgTimeout(properties.sendTimeoutMillis());
        producer.setRetryTimesWhenSendFailed(2);
        producer.start();
        log.info("RocketMQ 生产者已启动: group={}, namesrv={}", properties.producerGroup(), properties.namesrvAddr());
        return producer;
    }

    /**
     * 消费者实例的创建点，抽出来是为了让装配逻辑可测。
     *
     * <p>{@code DefaultMQPushConsumer.start()} 会去 namesrv 拉路由：本机有没有跑 RocketMQ
     * 决定了它是抛异常还是正常返回。（曾经有两条单测断言"namesrv 不可达必须抛"，
     * 开发机装了 broker 就连着红。）现在测试用 mock 替换这个工厂，装配参数与调用顺序
     * 与环境无关，真链路交给 *IT。</p>
     */
    DefaultMQPushConsumer createConsumer(String group) {
        return new DefaultMQPushConsumer(group);
    }

    /**
     * 顺序消费者。同一个消费组内，一个队列同一时刻只被一个线程消费，
     * 这是「同一运单的消息按序处理」的落点。
     */
    @Bean(destroyMethod = "shutdown")
    @ConditionalOnProperty(name = "asura.rocketmq.listener-enabled", havingValue = "true", matchIfMissing = true)
    DefaultMQPushConsumer parcelTraceConsumer(RocketMqProperties properties, ParcelTraceListener listener)
            throws MQClientException {
        DefaultMQPushConsumer consumer = createConsumer(properties.traceConsumerGroup());
        consumer.setNamesrvAddr(properties.namesrvAddr());
        consumer.subscribe(properties.traceTopic(), MessageTags.TRACE_SUBSCRIPTION);
        consumer.registerMessageListener(listener);
        consumer.start();
        log.info("轨迹消费者已启动: group={}, topic={}, tag={}",
                properties.traceConsumerGroup(), properties.traceTopic(), MessageTags.TRACE_SUBSCRIPTION);
        return consumer;
    }

    /**
     * 告警消费者。告警不需要保序，用并发消费换取吞吐；
     * 与顺序消费者分属不同消费组，同一批消息互不影响各自的位点。
     */
    @Bean(destroyMethod = "shutdown")
    @ConditionalOnProperty(name = "asura.rocketmq.listener-enabled", havingValue = "true", matchIfMissing = true)
    DefaultMQPushConsumer parcelAlertConsumer(RocketMqProperties properties, ParcelAlertListener listener)
            throws MQClientException {
        DefaultMQPushConsumer consumer = createConsumer(properties.alertConsumerGroup());
        consumer.setNamesrvAddr(properties.namesrvAddr());
        consumer.subscribe(properties.traceTopic(), MessageTags.ALERT_SUBSCRIPTION);
        consumer.registerMessageListener(listener);
        consumer.start();
        log.info("告警消费者已启动: group={}, topic={}, tag={}",
                properties.alertConsumerGroup(), properties.traceTopic(), MessageTags.ALERT_SUBSCRIPTION);
        return consumer;
    }
}
