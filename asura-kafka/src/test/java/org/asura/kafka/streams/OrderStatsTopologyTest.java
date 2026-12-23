package org.asura.kafka.streams;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Properties;
import org.apache.kafka.common.serialization.LongDeserializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.StreamsConfig;
import org.apache.kafka.streams.TestInputTopic;
import org.apache.kafka.streams.TestOutputTopic;
import org.apache.kafka.streams.TopologyTestDriver;
import org.asura.kafka.config.KafkaTopic;
import org.asura.kafka.domain.OrderEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;

/**
 * 拓扑测试：用 TopologyTestDriver 在内存里跑，不需要 broker，毫秒级。
 */
class OrderStatsTopologyTest {

    @Test
    @DisplayName("按商品名累计件数，结果写到统计 topic")
    void shouldCountByItemName() {
        StreamsBuilder builder = new StreamsBuilder();
        OrderStatsTopology.apply(builder);

        Properties props = new Properties();
        props.put(StreamsConfig.APPLICATION_ID_CONFIG, "order-stats-test");
        // 不连真集群，但配置项必须存在
        props.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, "dummy:1234");

        try (TopologyTestDriver driver = new TopologyTestDriver(builder.build(), props)) {
            TestInputTopic<String, OrderEvent> input = driver.createInputTopic(
                    KafkaTopic.ORDER_EVENTS, new StringSerializer(), new JacksonJsonSerializer<>());
            TestOutputTopic<String, Long> output = driver.createOutputTopic(
                    KafkaTopic.ORDER_STATS, new StringDeserializer(), new LongDeserializer());

            input.pipeInput("o1", new OrderEvent("o1", "机械键盘", 2, new BigDecimal("599.00")));
            input.pipeInput("o2", new OrderEvent("o2", "机械键盘", 3, new BigDecimal("599.00")));
            input.pipeInput("o3", new OrderEvent("o3", "人体工学椅", 1, new BigDecimal("1899.00")));

            // KTable 输出的是变更流，取每个 key 的最后一次值就是当前结果
            Map<String, Long> counts = output.readKeyValuesToMap();
            assertThat(counts)
                    .containsEntry("机械键盘", 5L)
                    .containsEntry("人体工学椅", 1L);
        }
    }

    @Test
    @DisplayName("商品名为空时归到 unknown，不让整条流因 NPE 挂掉")
    void shouldGroupNullItemUnderUnknown() {
        StreamsBuilder builder = new StreamsBuilder();
        OrderStatsTopology.apply(builder);

        Properties props = new Properties();
        props.put(StreamsConfig.APPLICATION_ID_CONFIG, "order-stats-null-test");
        props.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, "dummy:1234");

        try (TopologyTestDriver driver = new TopologyTestDriver(builder.build(), props)) {
            TestInputTopic<String, OrderEvent> input = driver.createInputTopic(
                    KafkaTopic.ORDER_EVENTS, new StringSerializer(), new JacksonJsonSerializer<>());
            TestOutputTopic<String, Long> output = driver.createOutputTopic(
                    KafkaTopic.ORDER_STATS, new StringDeserializer(), new LongDeserializer());

            input.pipeInput("o1", new OrderEvent("o1", null, 1, new BigDecimal("1.00")));

            assertThat(output.readKeyValuesToMap()).containsEntry("unknown", 1L);
        }
    }
}
