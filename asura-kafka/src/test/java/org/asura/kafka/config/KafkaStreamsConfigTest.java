package org.asura.kafka.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.kstream.KStream;
import org.asura.kafka.domain.OrderEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Streams 开关：Bean 方法要真的把拓扑挂到 builder 上，而不是返回一个空流。
 */
class KafkaStreamsConfigTest {

    @Test
    @DisplayName("orderStatsStream 把拓扑注册进 builder，返回输入流")
    void registersTopology() {
        StreamsBuilder builder = new StreamsBuilder();

        KStream<String, OrderEvent> stream = new KafkaStreamsConfig().orderStatsStream(builder);

        assertThat(stream).isNotNull();
        // 拓扑里应当出现"源 topic + 聚合节点 + 输出 topic"
        String description = builder.build().describe().toString();
        assertThat(description).contains(KafkaTopic.ORDER_EVENTS).contains(KafkaTopic.ORDER_STATS);
    }
}