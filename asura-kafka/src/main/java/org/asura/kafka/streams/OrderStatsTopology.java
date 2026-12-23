package org.asura.kafka.streams;

import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.common.utils.Bytes;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.kstream.Consumed;
import org.apache.kafka.streams.kstream.Grouped;
import org.apache.kafka.streams.kstream.KStream;
import org.apache.kafka.streams.kstream.Materialized;
import org.apache.kafka.streams.kstream.Named;
import org.apache.kafka.streams.kstream.Produced;
import org.apache.kafka.streams.state.KeyValueStore;
import org.asura.kafka.config.KafkaTopic;
import org.asura.kafka.domain.OrderEvent;
import org.springframework.kafka.support.serializer.JacksonJsonSerde;

/**
 * 流处理拓扑：按商品名统计累计下单件数，结果落到 {@code asura.order.stats}。
 *
 * <p>写成静态方法而不是散在配置类里，是为了能用 {@code TopologyTestDriver} 直接测拓扑——
 * 不需要起 broker，纯内存、毫秒级。</p>
 *
 * <p>聚合结果存放在本地状态存储（默认 RocksDB），重启后从 changelog topic 恢复；
 * 这就是 KTable 与普通消费的区别：它记得住"之前累计到多少"。</p>
 */
public final class OrderStatsTopology {

    /** 输入/分组用的 JSON Serde。显式给类型，避免依赖消息头里的类型信息。 */
    public static final JacksonJsonSerde<OrderEvent> ORDER_EVENT_SERDE = new JacksonJsonSerde<>(OrderEvent.class);

    /** 状态存储名，排查时能按这个名字在日志里找到 RocksDB 目录。 */
    public static final String COUNT_STORE = "order-item-counts";

    private OrderStatsTopology() {
    }

    /**
     * 把拓扑挂到 builder 上。
     *
     * @return 原始事件流，返回它才能在 Spring 里当 Bean 注册（Bean 本身不是必需的）
     */
    public static KStream<String, OrderEvent> apply(StreamsBuilder builder) {
        KStream<String, OrderEvent> events = builder.stream(
                KafkaTopic.ORDER_EVENTS, Consumed.with(Serdes.String(), ORDER_EVENT_SERDE));

        events
                // 先剔掉"不该进统计"的记录，两条理由各对应一种真实事故：
                // ①值为 null（压缩 topic 的删除标记、生产者发了空值）：直接在 key mapper 里 NPE，
                //   Streams 线程死掉后会重新加入组、重放同一条——应用变成"不断重启、永远追不上"；
                // ②数量非正：消费端已经把它判成非法、重试后进死信，统计这边若无条件累加，
                //   一条 quantity=-5 就把累计件数扣掉 5，报表上看是"卖得少了"，没有任何线索。
                .filter((key, event) -> event != null && event.quantity() > 0, Named.as("valid-order-events"))
                // 商品名空白（null 或空串）归到 unknown：空串会在报表里变成一个看不见的分组
                .groupBy((key, event) -> event.itemName() == null || event.itemName().isBlank()
                                ? "unknown"
                                : event.itemName(),
                        Grouped.with(Serdes.String(), ORDER_EVENT_SERDE))
                // 累加件数而不是 count() 记录条数：一条事件可能代表 10 件
                .aggregate(
                        () -> 0L,
                        (itemName, event, total) -> total + event.quantity(),
                        Materialized.<String, Long, KeyValueStore<Bytes, byte[]>>as(COUNT_STORE)
                                .withKeySerde(Serdes.String())
                                .withValueSerde(Serdes.Long()))
                .toStream()
                .to(KafkaTopic.ORDER_STATS, Produced.with(Serdes.String(), Serdes.Long()));

        return events;
    }
}
