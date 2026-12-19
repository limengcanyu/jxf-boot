package org.asura.kafka.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/**
 * 启动时创建 topic（已存在则跳过）。
 *
 * <p>生产上 topic 通常由运维/平台预建并控制分区数与副本数，应用侧只做兜底声明；
 * 开发环境靠它省掉手工建 topic。分区数按"目标吞吐 ÷ 单分区吞吐"估，
 * 副本数在集群里至少 2，单机开发环境用 1。</p>
 */
@Configuration(proxyBeanMethods = false)
public class KafkaTopicConfig {

    @Bean
    public NewTopic orderEvents() {
        return TopicBuilder.name(KafkaTopic.ORDER_EVENTS).partitions(3).replicas(1).build();
    }

    /** 死信只需要 1 个分区：它不该产生流量，只用于人工排查与重放。 */
    @Bean
    public NewTopic orderEventsDeadLetter() {
        return TopicBuilder.name(KafkaTopic.ORDER_EVENTS_DLT).partitions(1).replicas(1).build();
    }

    @Bean
    public NewTopic orderStats() {
        return TopicBuilder.name(KafkaTopic.ORDER_STATS).partitions(1).replicas(1).build();
    }
}
