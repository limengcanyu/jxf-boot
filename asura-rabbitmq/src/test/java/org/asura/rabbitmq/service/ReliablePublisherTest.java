package org.asura.rabbitmq.service;

import org.asura.rabbitmq.config.AsuraRabbitProperties;
import org.asura.rabbitmq.exception.MessageNotRoutableException;
import org.asura.rabbitmq.exception.MessagePublishException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

/**
 * 可靠发送：这是整个模块里"最像生产代码"的一段，四种失败路径都必须抛出让业务回滚，
 * 否则就是"接口返回 202、库存永远不动"。
 * <p>
 * 用 mock 的 {@link RabbitTemplate} 而不是真 broker：这里要测的是<b>确认逻辑</b>
 * （ack / nack / 超时 / 退回 / 发送异常），真 broker 反而造不出这些组合。
 */
class ReliablePublisherTest {

    private static final String EXCHANGE = "asura.order.exchange";
    private static final String ROUTING_KEY = "order.created";

    private final RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
    private final AsuraRabbitProperties properties = new AsuraRabbitProperties(Duration.ofSeconds(1));
    private final ReliablePublisher publisher = new ReliablePublisher(rabbitTemplate, properties);

    private final AtomicReference<CorrelationData> capturedCorrelation = new AtomicReference<>();
    private final AtomicReference<MessagePostProcessor> capturedProcessor = new AtomicReference<>();

    @Test
    @DisplayName("成功：等到 ack 才返回，并给消息写上 messageId 与持久化投递模式")
    void publishWaitsForAckAndMarksMessagePersistent() {
        answerWith((data, mpp) -> data.getFuture().complete(new CorrelationData.Confirm(true, null)));

        String messageId = publisher.publish(EXCHANGE, ROUTING_KEY, "payload");

        assertThat(messageId).isNotBlank();
        verifyEnvelope(capturedProcessor.get(), messageId);
        assertThat(capturedCorrelation.get().getId()).as("correlation id 就是 messageId").isEqualTo(messageId);
    }

    @Test
    @DisplayName("broker 明确 nack：抛 MessagePublishException，带上原因")
    void publishFailsWhenBrokerRejects() {
        answerWith((data, mpp) -> data.getFuture().complete(new CorrelationData.Confirm(false, "no space left")));

        assertThatThrownBy(() -> publisher.publish(EXCHANGE, ROUTING_KEY, "payload"))
                .isInstanceOf(MessagePublishException.class)
                .hasMessageContaining("broker 拒绝接收消息")
                .hasMessageContaining("no space left");
    }

    @Test
    @DisplayName("确认超时：不能无限等，按配置的 publish-timeout 抛异常")
    void publishFailsOnConfirmTimeout() {
        ReliablePublisher quickPublisher = new ReliablePublisher(rabbitTemplate,
                new AsuraRabbitProperties(Duration.ofMillis(50)));
        // 不完成 future —— 模拟 broker 迟迟不确认
        answerWith((data, mpp) -> {
        });

        assertThatThrownBy(() -> quickPublisher.publish(EXCHANGE, ROUTING_KEY, "payload"))
                .isInstanceOf(MessagePublishException.class)
                .hasMessageContaining("等待 broker 确认超时");
    }

    @Test
    @DisplayName("确认异常完成：把原始 cause 带出去，不要吞成一句字符串")
    void publishFailsWhenConfirmFutureFails() {
        IllegalStateException cause = new IllegalStateException("channel closed");
        answerWith((data, mpp) -> data.getFuture().completeExceptionally(cause));

        assertThatThrownBy(() -> publisher.publish(EXCHANGE, ROUTING_KEY, "payload"))
                .isInstanceOf(MessagePublishException.class)
                .hasMessageContaining("等待 broker 确认失败")
                .hasCauseInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("发送本身抛 AmqpException：包成 MessagePublishException，保留原始 cause")
    void publishFailsOnAmqpException() {
        AmqpException boom = new AmqpException("connection refused");
        doThrow(boom).when(rabbitTemplate)
                .convertAndSend(eq(EXCHANGE), eq(ROUTING_KEY), any(), any(MessagePostProcessor.class),
                        any(CorrelationData.class));

        assertThatThrownBy(() -> publisher.publish(EXCHANGE, ROUTING_KEY, "payload"))
                .isInstanceOf(MessagePublishException.class)
                .hasMessageContaining("消息发送异常")
                .hasCause(boom);
    }

    @Test
    @DisplayName("broker ack 但消息被退回（没有队列匹配路由键）：抛 MessageNotRoutableException")
    void publishFailsWhenMessageReturned() {
        answerWith((data, mpp) -> {
            data.getFuture().complete(new CorrelationData.Confirm(true, null));
            data.setReturned(new ReturnedMessage(new Message(new byte[0]), 312, "NO_ROUTE", EXCHANGE, ROUTING_KEY));
        });

        assertThatThrownBy(() -> publisher.publish(EXCHANGE, ROUTING_KEY, "payload"))
                .isInstanceOf(MessageNotRoutableException.class)
                .hasMessageContaining(EXCHANGE)
                .hasMessageContaining(ROUTING_KEY);
    }

    @Test
    @DisplayName("等待中被中断：保留中断标志并抛异常，不能假装成功")
    void publishFailsWhenInterrupted() {
        answerWith((data, mpp) -> {
        });

        Thread.currentThread().interrupt();
        try {
            assertThatThrownBy(() -> publisher.publish(EXCHANGE, ROUTING_KEY, "payload"))
                    .isInstanceOf(MessagePublishException.class)
                    .hasMessageContaining("被中断");
            assertThat(Thread.currentThread().isInterrupted()).as("中断标志必须保留").isTrue();
        } finally {
            Thread.interrupted();
        }
    }

    /**
     * mock 模板：发送时记下 correlation 与消息后处理器，再按用例要求完成 confirm future。
     */
    private void answerWith(java.util.function.BiConsumer<CorrelationData, MessagePostProcessor> confirmer) {
        doAnswer(invocation -> {
            CorrelationData data = invocation.getArgument(4);
            MessagePostProcessor processor = invocation.getArgument(3);
            capturedCorrelation.set(data);
            capturedProcessor.set(processor);
            confirmer.accept(data, processor);
            return null;
        }).when(rabbitTemplate)
                .convertAndSend(eq(EXCHANGE), eq(ROUTING_KEY), any(), any(MessagePostProcessor.class),
                        any(CorrelationData.class));
    }

    private static void verifyEnvelope(MessagePostProcessor processor, String messageId) {
        // 入参故意设成 NON_PERSISTENT：MessageProperties 的默认值本来就是 PERSISTENT，
        // 用默认值测不出「处理器有没有真的把投递模式改过来」
        MessageProperties incoming = new MessageProperties();
        incoming.setDeliveryMode(MessageDeliveryMode.NON_PERSISTENT);
        Message processed = processor.postProcessMessage(new Message("body".getBytes(), incoming));

        assertThat(processed.getMessageProperties().getMessageId()).isEqualTo(messageId);
        assertThat(processed.getMessageProperties().getDeliveryMode())
                .as("持久化消息 + durable 队列，broker 重启才不丢").isEqualTo(MessageDeliveryMode.PERSISTENT);
    }
}