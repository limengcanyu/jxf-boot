package org.asura.kafka.config;

/**
 * topic 名的唯一出处：代码里不要写字符串字面量，改名时不会漏掉监听器。
 */
public final class KafkaTopic {

    /** 订单事件，key 为 orderId，保证同一订单进同一分区从而有序。 */
    public static final String ORDER_EVENTS = "asura.order.events";

    /**
     * 死信 topic。
     *
     * <p>名字必须和 {@code DeadLetterPublishingRecoverer} 的默认规则一致，否则消息会被写到一个
     * 没人监听的 topic 上，看起来"死信凭空消失"。spring-kafka 4.x 的默认后缀是 <b>{@code -dlt}</b>
     * （跟 KIP-1191 对齐），不是老版本文档里的 {@code .DLT}——按老写法配，broker 会自己建一个
     * {@code xxx-dlt} 出来，而你的监听器还在看 {@code xxx.DLT}。</p>
     */
    public static final String ORDER_EVENTS_DLT = "asura.order.events-dlt";

    /** Streams 聚合结果：商品名 → 累计下单件数。 */
    public static final String ORDER_STATS = "asura.order.stats";

    private KafkaTopic() {
    }
}
