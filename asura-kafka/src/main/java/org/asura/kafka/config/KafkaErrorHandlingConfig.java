package org.asura.kafka.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/**
 * 消费失败的处理策略：重试有限次，还不行就进死信 topic。
 *
 * <p>Boot 会自动把容器上唯一的 {@link CommonErrorHandler} Bean 装到监听容器，
 * 所以这里只需要声明 Bean，不用手工构造容器工厂。</p>
 *
 * <p>不配的话用的是默认处理器：默认只打日志、跳过，消息就悄悄没了——这是很多"消息丢了"的真实原因。</p>
 */
@Slf4j
@Configuration(proxyBeanMethods = false)
public class KafkaErrorHandlingConfig {

    @Bean
    public CommonErrorHandler kafkaErrorHandler(KafkaTemplate<Object, Object> kafkaTemplate) {
        // 默认发到 "<原 topic>.DLT"，分区沿用原记录；需要改名字才用另一个构造器传 TopicPartition
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(kafkaTemplate);

        // 间隔 500ms、最多重试 2 次：瞬时抖动（数据库连接池打满、下游超时）通常能缓过来
        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, new FixedBackOff(500L, 2L));

        // 参数非法这类异常重试一万次也是失败，直接进死信，别白白拖慢整个分区
        handler.addNotRetryableExceptions(IllegalArgumentException.class);

        // 进了死信就提交位移，否则重启后会反复处理同一条永远失败的消息
        handler.setCommitRecovered(true);

        handler.setRetryListeners((record, ex, deliveryAttempt) -> log.warn(
                "消费失败，第 {} 次: topic={}, partition={}, offset={}, cause={}",
                deliveryAttempt, record.topic(), record.partition(), record.offset(), ex.getMessage()));

        return handler;
    }
}
