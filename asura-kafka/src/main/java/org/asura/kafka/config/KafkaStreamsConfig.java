package org.asura.kafka.config;

import org.apache.kafka.streams.kstream.KStream;
import org.apache.kafka.streams.StreamsBuilder;
import org.asura.kafka.domain.OrderEvent;
import org.asura.kafka.streams.OrderStatsTopology;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafkaStreams;

/**
 * Kafka Streams 示例开关。
 *
 * <p>默认关闭：Streams 一旦启用就会常驻一组线程、需要 application-id 与状态目录，
 * 跟"发一条消息看看"的入门示例混在一起会让人摸不着头脑，也让本地启动变慢。
 * 想看流处理，加 {@code --asura.kafka.streams.enabled=true}。</p>
 *
 * <p>application-id 用 {@code spring.kafka.streams.application-id}，同一个应用多实例必须是同一个 id
 * （靠它做分区分配），不同应用必须不同（否则会抢同一份状态）。</p>
 */
@Configuration(proxyBeanMethods = false)
@EnableKafkaStreams
@ConditionalOnProperty(name = "asura.kafka.streams.enabled", havingValue = "true")
public class KafkaStreamsConfig {

    @Bean
    public KStream<String, OrderEvent> orderStatsStream(StreamsBuilder streamsBuilder) {
        return OrderStatsTopology.apply(streamsBuilder);
    }
}
