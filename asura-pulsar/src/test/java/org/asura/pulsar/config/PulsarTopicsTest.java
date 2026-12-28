package org.asura.pulsar.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 配置绑定：topic 与订阅名写错不如启动就失败。
 */
class PulsarTopicsTest {

    private static final String ORDER = "persistent://public/default/asura-orders";

    @Test
    @DisplayName("四个配置齐全时构造成功")
    void shouldBindCompleteConfiguration() {
        PulsarTopics topics = new PulsarTopics(ORDER, ORDER + "-dlq", "billing", "audit");

        assertThat(topics.orderTopic()).isEqualTo(ORDER);
        assertThat(topics.deadLetterTopic()).isEqualTo(ORDER + "-dlq");
        assertThat(topics.billingSubscription()).isEqualTo("billing");
        assertThat(topics.auditSubscription()).isEqualTo("audit");
    }

    @Test
    @DisplayName("topic 为空直接拒绝")
    void shouldRejectBlankTopic() {
        assertThatThrownBy(() -> new PulsarTopics(" ", ORDER + "-dlq", "billing", "audit"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("order-topic");
    }

    /**
     * 空白串与 null 是两条不同的判断（`value == null || value.isBlank()`）：只测空白串，
     * "null 也要拦"这条短路分支永远没人走过。配置绑定时漏项给的就是 null。
     */
    @Test
    @DisplayName("topic 为 null 也拒绝：配置漏项绑出来的是 null，不是空白串")
    void shouldRejectNullTopic() {
        assertThatThrownBy(() -> new PulsarTopics(null, ORDER + "-dlq", "billing", "audit"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("order-topic");
    }

    @Test
    @DisplayName("死信 topic 为空也拒绝——四个字段各自都要校验，不是只看第一个")
    void shouldRejectBlankDeadLetterTopic() {
        assertThatThrownBy(() -> new PulsarTopics(ORDER, " ", "billing", "audit"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("dead-letter-topic");
    }

    @Test
    @DisplayName("审计订阅名为空也拒绝")
    void shouldRejectBlankAuditSubscription() {
        assertThatThrownBy(() -> new PulsarTopics(ORDER, ORDER + "-dlq", "billing", " "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("audit-subscription");
    }

    @Test
    @DisplayName("订阅名为空直接拒绝——订阅名就是位点存储的键")
    void shouldRejectBlankSubscription() {
        assertThatThrownBy(() -> new PulsarTopics(ORDER, ORDER + "-dlq", "", "audit"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("billing-subscription");
    }

    @Test
    @DisplayName("记账与审计共用一个订阅名会被拒绝，否则消息被两边分走、各收一半")
    void shouldRejectSharedSubscriptionName() {
        assertThatThrownBy(() -> new PulsarTopics(ORDER, ORDER + "-dlq", "same", "same"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("订阅名")
                .hasMessageContaining("same");
    }

    @Test
    @DisplayName("死信 topic 与业务 topic 相同会被拒绝，否则会自己消费自己")
    void shouldRejectSameTopicForDeadLetter() {
        assertThatThrownBy(() -> new PulsarTopics(ORDER, ORDER, "billing", "audit"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("死信");
    }
}