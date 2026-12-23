package org.asura.pulsar.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * topic 与订阅名集中配置：写死在注解里的话，换环境（本地 / 预发 / 生产）就得改代码。
 *
 * <p>订阅名同样要外部化：订阅名就是 Pulsar 里保存消费位点的那把钥匙，
 * 改一个字符等于换了一个新订阅，会从头开始消费。</p>
 *
 * @param orderTopic          订单事件 topic，形如 {@code persistent://public/default/asura-orders}
 * @param deadLetterTopic     重试用尽后消息的去处
 * @param billingSubscription 记账订阅名（Shared）
 * @param auditSubscription   审计订阅名（Exclusive）
 */
@ConfigurationProperties("asura.pulsar")
public record PulsarTopics(
        String orderTopic,
        String deadLetterTopic,
        String billingSubscription,
        String auditSubscription) {

    public PulsarTopics {
        requireText(orderTopic, "asura.pulsar.order-topic");
        requireText(deadLetterTopic, "asura.pulsar.dead-letter-topic");
        requireText(billingSubscription, "asura.pulsar.billing-subscription");
        requireText(auditSubscription, "asura.pulsar.audit-subscription");
        if (orderTopic.equals(deadLetterTopic)) {
            throw new IllegalArgumentException("死信 topic 不能与业务 topic 相同");
        }
        // 同一个 topic 上的两个监听器共用订阅名，等于变成一个订阅：消息在两者之间分摊，
        // 记账拿到一半、审计拿到另一半，两边都不报错，只是数据悄悄少了一半。
        if (billingSubscription.equals(auditSubscription)) {
            throw new IllegalArgumentException(
                    "记账与审计不能共用订阅名 " + billingSubscription + "：会变成一个订阅，消息被两边分走");
        }
    }

    private static void requireText(String value, String key) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(key + " 不能为空");
        }
    }
}