package org.asura.pulsar.listener;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.math.BigDecimal;
import org.apache.pulsar.client.api.SubscriptionType;
import org.apache.pulsar.common.schema.SchemaType;
import org.asura.pulsar.domain.OrderEvent;
import org.asura.pulsar.domain.OrderEventType;
import org.asura.pulsar.exception.OrderEventRejectedException;
import org.asura.pulsar.service.AuditTrail;
import org.asura.pulsar.service.BillingProjection;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.pulsar.annotation.PulsarListener;
import org.springframework.pulsar.listener.AckMode;

/**
 * 两个消费者的注解契约与失败行为。
 *
 * <p>这些属性写错不会编译失败，也不会启动失败：把记账的 Shared 写成 Exclusive，扩容时第二个实例
 * 直接抢不到订阅；把 ackMode 从 RECORD 改回默认 BATCH，一批里第 3 条失败会让前 2 条一起重投，
 * 吞吐掉一个量级但功能"看起来正常"。
 */
@DisplayName("BillingListener / AuditListener：注解契约与失败传播")
class OrderListenersTest {

    private final BillingProjection projection = mock(BillingProjection.class);

    @Test
    @DisplayName("记账消费者：Shared 订阅 + 每条一 ack + 挂死信 customizer")
    void billingListenerContract() throws Exception {
        PulsarListener annotation = BillingListener.class
                .getDeclaredMethod("onOrderEvent", OrderEvent.class)
                .getAnnotation(PulsarListener.class);

        assertThat(annotation.subscriptionType())
                .as("Shared 才能水平扩容分摊消息")
                .containsExactly(SubscriptionType.Shared);
        assertThat(annotation.ackMode()).isEqualTo(AckMode.RECORD);
        assertThat(annotation.schemaType()).isEqualTo(SchemaType.JSON);
        assertThat(annotation.topics()).containsExactly("${asura.pulsar.order-topic}");
        assertThat(annotation.subscriptionName()).isEqualTo("${asura.pulsar.billing-subscription}");
        assertThat(annotation.consumerCustomizer())
                .as("死信策略靠这个名字挂上去，改了就静默失效")
                .isEqualTo("billingConsumerCustomizer");
    }

    @Test
    @DisplayName("审计消费者：Exclusive 订阅，且不挂错误处理器（宁可卡住也不丢审计）")
    void auditListenerContract() throws Exception {
        PulsarListener annotation = AuditListener.class
                .getDeclaredMethod("onOrderEvent", OrderEvent.class)
                .getAnnotation(PulsarListener.class);

        assertThat(annotation.subscriptionType()).containsExactly(SubscriptionType.Exclusive);
        assertThat(annotation.ackMode()).isEqualTo(AckMode.RECORD);
        assertThat(annotation.subscriptionName()).isEqualTo("${asura.pulsar.audit-subscription}");
        assertThat(annotation.consumerCustomizer()).isEmpty();
        assertThat(annotation.pulsarConsumerErrorHandler())
                .as("配了 recoverer 就等于允许把审计事件丢进死信")
                .isEmpty();
    }

    @Test
    @DisplayName("记账消费者正常路径：直接交给投影")
    void billingDelegatesToProjection() {
        OrderEvent event = OrderEvent.of("A1", 1, OrderEventType.CREATED, new BigDecimal("1.00"));

        new BillingListener(projection).onOrderEvent(event);

        verify(projection).apply(event);
    }

    @Test
    @DisplayName("业务校验失败必须原样抛出去，否则消息会被当成处理成功而 ack 掉")
    void billingRethrowsRejection() {
        OrderEvent event = OrderEvent.of("A1", 2, OrderEventType.PAID, new BigDecimal("1.00"));
        OrderEventRejectedException rejection = new OrderEventRejectedException("状态不合法");
        doThrow(rejection).when(projection).apply(event);

        assertThatThrownBy(() -> new BillingListener(projection).onOrderEvent(event))
                .as("抛的是同一个异常实例，不是包一层新的")
                .isSameAs(rejection);
    }

    @Test
    @DisplayName("审计消费者把事件追加进审计流，重复序号被幂等挡掉")
    void auditAppendsWithIdempotency() {
        AuditTrail trail = new AuditTrail();
        AuditListener listener = new AuditListener(trail);
        OrderEvent event = OrderEvent.of("A1", 1, OrderEventType.CREATED, new BigDecimal("1.00"));

        listener.onOrderEvent(event);
        listener.onOrderEvent(event);

        assertThat(trail.snapshot()).containsExactly(event);
        assertThat(trail.acceptedCount()).isEqualTo(1);
        assertThat(trail.droppedCount()).isEqualTo(1);
    }
}