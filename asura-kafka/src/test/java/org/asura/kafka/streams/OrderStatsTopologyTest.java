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

    /**
     * 值为 null 的记录（压缩 topic 的删除标记、或生产者手滑发了空值）不能让拓扑抛 NPE。
     *
     * <p>Streams 的处理器抛未捕获异常时线程会死掉、由客户端重新加入组再重放同一条记录——
     * 一条空值就能把统计应用变成"不断重启、永远追不上"的状态，日志里只有一行 NPE。
     * 正确做法是把它当"没有事件"跳过。
     */
    @Test
    @DisplayName("值为 null 的记录被跳过，不打死流线程")
    void shouldSkipNullValue() {
        StreamsBuilder builder = new StreamsBuilder();
        OrderStatsTopology.apply(builder);

        Properties props = new Properties();
        props.put(StreamsConfig.APPLICATION_ID_CONFIG, "order-stats-null-value-test");
        props.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, "dummy:1234");

        try (TopologyTestDriver driver = new TopologyTestDriver(builder.build(), props)) {
            TestInputTopic<String, OrderEvent> input = driver.createInputTopic(
                    KafkaTopic.ORDER_EVENTS, new StringSerializer(), new JacksonJsonSerializer<>());
            TestOutputTopic<String, Long> output = driver.createOutputTopic(
                    KafkaTopic.ORDER_STATS, new StringDeserializer(), new LongDeserializer());

            input.pipeInput("o-null", null);
            input.pipeInput("o1", new OrderEvent("o1", "机械键盘", 2, new BigDecimal("599.00")));

            assertThat(output.readKeyValuesToMap()).containsExactly(Map.entry("机械键盘", 2L));
        }
    }

    /**
     * 数量非法的记录不进统计。
     *
     * <p>消费端把 {@code quantity <= 0} 判成非法、重试后进死信；统计这边若无条件累加，
     * 一条 {@code quantity = -5} 就会把"机械键盘"的累计件数扣掉 5——同一份数据两个结论，
     * 而且扣减是无声的，报表上是"卖得少了"，没有别的线索。
     */
    @Test
    @DisplayName("数量非法的记录不计入累计件数")
    void shouldIgnoreInvalidQuantity() {
        StreamsBuilder builder = new StreamsBuilder();
        OrderStatsTopology.apply(builder);

        Properties props = new Properties();
        props.put(StreamsConfig.APPLICATION_ID_CONFIG, "order-stats-invalid-quantity-test");
        props.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, "dummy:1234");

        try (TopologyTestDriver driver = new TopologyTestDriver(builder.build(), props)) {
            TestInputTopic<String, OrderEvent> input = driver.createInputTopic(
                    KafkaTopic.ORDER_EVENTS, new StringSerializer(), new JacksonJsonSerializer<>());
            TestOutputTopic<String, Long> output = driver.createOutputTopic(
                    KafkaTopic.ORDER_STATS, new StringDeserializer(), new LongDeserializer());

            input.pipeInput("o1", new OrderEvent("o1", "机械键盘", 2, new BigDecimal("599.00")));
            input.pipeInput("o-bad", new OrderEvent("o-bad", "机械键盘", -5, new BigDecimal("599.00")));
            input.pipeInput("o-zero", new OrderEvent("o-zero", "机械键盘", 0, new BigDecimal("599.00")));
            // 0 件的记录换成另一个商品名：累计值同样是 0，但它会凭空建出一个「鼠标 = 0」的分组，
            // 报表里就多一行卖不动的商品——`quantity > 0` 写成 `>= 0` 时只有这种输入能看出来
            input.pipeInput("o-zero-2", new OrderEvent("o-zero-2", "鼠标", 0, new BigDecimal("99.00")));

            assertThat(output.readKeyValuesToMap()).containsExactly(Map.entry("机械键盘", 2L));
        }
    }

    /** 商品名是空串（不是 null）也要归到 unknown：空串在报表里是一个看不见的分组。 */
    @Test
    @DisplayName("商品名为空白串时也归到 unknown")
    void shouldGroupBlankItemUnderUnknown() {
        StreamsBuilder builder = new StreamsBuilder();
        OrderStatsTopology.apply(builder);

        Properties props = new Properties();
        props.put(StreamsConfig.APPLICATION_ID_CONFIG, "order-stats-blank-item-test");
        props.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, "dummy:1234");

        try (TopologyTestDriver driver = new TopologyTestDriver(builder.build(), props)) {
            TestInputTopic<String, OrderEvent> input = driver.createInputTopic(
                    KafkaTopic.ORDER_EVENTS, new StringSerializer(), new JacksonJsonSerializer<>());
            TestOutputTopic<String, Long> output = driver.createOutputTopic(
                    KafkaTopic.ORDER_STATS, new StringDeserializer(), new LongDeserializer());

            input.pipeInput("o1", new OrderEvent("o1", "   ", 3, new BigDecimal("1.00")));

            assertThat(output.readKeyValuesToMap()).containsExactly(Map.entry("unknown", 3L));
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
