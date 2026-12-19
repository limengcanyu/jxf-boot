package org.asura.pulsar.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.concurrent.TimeUnit;
import org.apache.pulsar.client.api.ConsumerBuilder;
import org.apache.pulsar.client.api.DeadLetterPolicy;
import org.asura.pulsar.domain.OrderEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * 记账消费者的失败处理：负确认延迟与死信策略。
 *
 * <p>这两项都挂在订阅上，写错的表现不是报错而是"重试像没有一样"——默认负确认延迟 60 秒，
 * 一次瞬时故障要等一分钟；死信策略漏配则毒消息永远重投，位点卡死在某一条上。
 */
@DisplayName("PulsarConsumerConfig：负确认与死信策略")
class PulsarConsumerConfigTest {

    private static final String ORDER_TOPIC = "persistent://public/default/asura-orders";
    private static final String DLQ_TOPIC = "persistent://public/default/asura-orders-dlq";

    private final PulsarConsumerConfig config = new PulsarConsumerConfig();
    private final PulsarTopics topics = new PulsarTopics(ORDER_TOPIC, DLQ_TOPIC, "billing", "audit");

    @Test
    @DisplayName("负确认延迟是 500ms，不是默认的 60 秒")
    void shouldSetShortNegativeAckDelay() {
        ConsumerBuilder<OrderEvent> builder = builder();

        config.billingConsumerCustomizer(topics).customize(builder);

        verify(builder).negativeAckRedeliveryDelay(500L, TimeUnit.MILLISECONDS);
    }

    @Test
    @DisplayName("死信策略指向配置里的死信 topic，最多重投 2 次")
    void shouldConfigureDeadLetterPolicy() {
        ConsumerBuilder<OrderEvent> builder = builder();

        config.billingConsumerCustomizer(topics).customize(builder);

        ArgumentCaptor<DeadLetterPolicy> captor = ArgumentCaptor.forClass(DeadLetterPolicy.class);
        verify(builder).deadLetterPolicy(captor.capture());
        DeadLetterPolicy policy = captor.getValue();
        assertThat(policy.getMaxRedeliverCount()).isEqualTo(2);
        assertThat(policy.getDeadLetterTopic())
                .as("死信 topic 必须来自配置，不能写死在注解里")
                .isEqualTo(DLQ_TOPIC);
    }

    @Test
    @DisplayName("换一个死信 topic 配置，策略跟着变（不是硬编码）")
    void shouldFollowConfiguredDeadLetterTopic() {
        ConsumerBuilder<OrderEvent> builder = builder();
        PulsarTopics other = new PulsarTopics(ORDER_TOPIC, ORDER_TOPIC + "-poison", "billing", "audit");

        config.billingConsumerCustomizer(other).customize(builder);

        ArgumentCaptor<DeadLetterPolicy> captor = ArgumentCaptor.forClass(DeadLetterPolicy.class);
        verify(builder).deadLetterPolicy(captor.capture());
        assertThat(captor.getValue().getDeadLetterTopic()).isEqualTo(ORDER_TOPIC + "-poison");
    }

    @SuppressWarnings("unchecked")
    private static ConsumerBuilder<OrderEvent> builder() {
        ConsumerBuilder<OrderEvent> builder = mock(ConsumerBuilder.class);
        // 两个方法都是链式的，返回自身才不会在链上 NPE
        when(builder.negativeAckRedeliveryDelay(anyLong(), any())).thenReturn(builder);
        when(builder.deadLetterPolicy(any())).thenReturn(builder);
        return builder;
    }
}