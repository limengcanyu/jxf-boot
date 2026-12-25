package org.asura.pulsar.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import org.apache.pulsar.client.api.MessageId;
import org.apache.pulsar.client.api.Schema;
import org.apache.pulsar.common.schema.SchemaType;
import org.apache.pulsar.client.api.TypedMessageBuilder;
import org.asura.pulsar.config.PulsarTopics;
import org.asura.pulsar.domain.OrderEvent;
import org.asura.pulsar.domain.OrderEventType;
import org.asura.pulsar.exception.OrderPublishException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.pulsar.PulsarException;
import org.springframework.pulsar.core.PulsarOperations;
import org.springframework.pulsar.core.PulsarTemplate;
import org.springframework.pulsar.core.TypedMessageBuilderCustomizer;

/**
 * 发消息这一步的三个契约：发给哪个 topic、带什么 schema、key 是不是订单号。
 *
 * <p>三者都会"静默"出错：topic 发错只有下游收不到；schema 退化成 BYTES 时消费端拿到 byte[]，
 * 要到反序列化才炸；key 丢了则同一订单的消息散到不同消费者，局部顺序直接失效。
 */
@DisplayName("OrderEventPublisher：topic / schema / key")
class OrderEventPublisherTest {

    private static final String ORDER_TOPIC = "persistent://public/default/asura-orders";

    private PulsarTemplate<OrderEvent> template;
    private PulsarOperations.SendMessageBuilder<OrderEvent> builder;
    private MessageId messageId;
    private OrderEventPublisher publisher;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        template = mock(PulsarTemplate.class);
        builder = mock(PulsarOperations.SendMessageBuilder.class);
        messageId = mock(MessageId.class);

        when(template.newMessage(any())).thenReturn(builder);
        when(builder.withTopic(any())).thenReturn(builder);
        when(builder.withSchema(any())).thenReturn(builder);
        when(builder.withMessageCustomizer(any())).thenReturn(builder);
        when(builder.send()).thenReturn(messageId);

        publisher = new OrderEventPublisher(
                template, new PulsarTopics(ORDER_TOPIC, ORDER_TOPIC + "-dlq", "billing", "audit"));
    }

    @AfterEach
    void tearDown() {
        publisher.resetCounters();
    }

    @Test
    @DisplayName("resetCounters 把已发布数清零——监控面板靠它按批次重新计数")
    void shouldResetPublishedCount() {
        publisher.publish(event(1, OrderEventType.CREATED, "9.90"));
        publisher.publish(event(2, OrderEventType.PAID, "9.90"));
        assertThat(publisher.publishedCount()).isEqualTo(2);

        publisher.resetCounters();

        assertThat(publisher.publishedCount()).isZero();
    }

    @Test
    @DisplayName("返回 broker 的 messageId，并计入已发布数")
    void shouldReturnMessageIdAndCount() {
        MessageId result = publisher.publish(event(1, OrderEventType.CREATED, "9.90"));

        assertThat(result).isSameAs(messageId);
        assertThat(publisher.publishedCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("topic 来自配置，不是写死的字符串")
    void shouldSendToConfiguredTopic() {
        publisher.publish(event(1, OrderEventType.CREATED, "9.90"));

        verify(builder).withTopic(ORDER_TOPIC);
    }

    @Test
    @DisplayName("显式声明 JSON schema：默认的 BYTES 会让消费端收到 byte[]")
    void shouldUseJsonSchema() {
        publisher.publish(event(1, OrderEventType.CREATED, "9.90"));

        ArgumentCaptor<Schema<OrderEvent>> captor = ArgumentCaptor.forClass(Schema.class);
        verify(builder).withSchema(captor.capture());
        assertThat(captor.getValue().getSchemaInfo().getType())
                .as("退化成 BYTES 时消费端拿到的是 byte[]")
                .isEqualTo(SchemaType.JSON);
    }

    @Test
    @DisplayName("消息 key 是订单号，Key_Shared 保序的前提")
    void shouldUseOrderIdAsKey() {
        publisher.publish(event(7, OrderEventType.PAID, "5.00"));

        ArgumentCaptor<TypedMessageBuilderCustomizer<OrderEvent>> captor =
                ArgumentCaptor.forClass(TypedMessageBuilderCustomizer.class);
        verify(builder).withMessageCustomizer(captor.capture());

        @SuppressWarnings("unchecked")
        TypedMessageBuilder<OrderEvent> typedBuilder = mock(TypedMessageBuilder.class);
        captor.getValue().customize(typedBuilder);

        verify(typedBuilder).key("A1");
    }

    @Test
    @DisplayName("broker 写入失败必须抛出去，不能吞掉；计数不增加")
    void shouldWrapPublishFailure() {
        when(builder.send()).thenThrow(new PulsarException("broker 不可达"));

        assertThatThrownBy(() -> publisher.publish(event(3, OrderEventType.SHIPPED, null)))
                .isInstanceOf(OrderPublishException.class)
                .hasMessageContaining("orderId=A1")
                .hasMessageContaining("sequence=3")
                .hasCauseInstanceOf(PulsarException.class);
        assertThat(publisher.publishedCount()).as("没发出去就不能算发布成功").isZero();
    }

    private static OrderEvent event(int sequence, OrderEventType type, String amount) {
        return OrderEvent.of("A1", sequence, type, amount == null ? null : new BigDecimal(amount));
    }
}