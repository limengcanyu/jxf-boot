package org.asura.rocketmq.support;

/**
 * 一个 topic 上的三个标签。
 *
 * <p>用 tag 而不是三个 topic：订阅关系还是同一份，运维只盯一个 topic；
 * 过滤在 broker 端完成，消费者不会收到不需要的消息。</p>
 *
 * <p>注意 tag 过滤是精确匹配加上 {@code ||} 组合，不支持通配：
 * 写 {@code "*"} 才是全收，写成 {@code "TRACE*"} 是收不到任何消息的。</p>
 */
public final class MessageTags {

    /** 正常轨迹。 */
    public static final String TRACE = "TRACE";

    /** 异常轨迹，需要即时告警。 */
    public static final String ALERT = "ALERT";

    /** 超时提醒，以延迟消息投递。 */
    public static final String REMINDER = "REMINDER";

    /** 轨迹消费者：只要 TRACE。 */
    public static final String TRACE_SUBSCRIPTION = TRACE;

    /** 告警消费者：ALERT 与 REMINDER 一起收，按 tag 分流。 */
    public static final String ALERT_SUBSCRIPTION = ALERT + " || " + REMINDER;

    private MessageTags() {
    }
}
