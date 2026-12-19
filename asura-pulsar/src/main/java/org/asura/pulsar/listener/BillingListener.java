package org.asura.pulsar.listener;

import org.apache.pulsar.client.api.SubscriptionType;
import org.apache.pulsar.common.schema.SchemaType;
import org.asura.pulsar.domain.OrderEvent;
import org.asura.pulsar.service.BillingProjection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.pulsar.annotation.PulsarListener;
import org.springframework.pulsar.listener.AckMode;
import org.springframework.stereotype.Component;

/**
 * 记账消费者。
 *
 * <p>{@code subscriptionType = Shared}：同一订阅下多个实例分摊消息，扩容直接加实例。
 * 代价是消息不再严格有序，所以幂等与状态机都必须能容忍乱序（见 {@link BillingProjection}）。</p>
 *
 * <p>{@code ackMode = RECORD}：每处理完一条就 ack 一条。默认的 BATCH 是在整批处理完后统一 ack，
 * 一批里第 3 条失败会导致前 2 条也被重投——重复消息虽然被幂等挡住了，
 * 但每次重投都要重新走一遍业务判断，吞吐会明显下降。</p>
 */
@Component
public class BillingListener {

    private static final Logger log = LoggerFactory.getLogger(BillingListener.class);

    private final BillingProjection projection;

    public BillingListener(BillingProjection projection) {
        this.projection = projection;
    }

    @PulsarListener(
            id = "billing-listener",
            topics = "${asura.pulsar.order-topic}",
            subscriptionName = "${asura.pulsar.billing-subscription}",
            subscriptionType = SubscriptionType.Shared,
            schemaType = SchemaType.JSON,
            ackMode = AckMode.RECORD,
            consumerCustomizer = "billingConsumerCustomizer",
            autoStartup = "${asura.pulsar.listener.auto-startup:true}")
    public void onOrderEvent(OrderEvent event) {
        try {
            projection.apply(event);
        } catch (RuntimeException e) {
            // Spring Pulsar 的错误处理只打 debug 日志，线上看不到；这里留一条 warn，
            // 保证每条进入重试的消息在应用日志里都留痕，能对上 DLQ 里的记录
            log.warn("处理订单事件失败，将重试或转入死信: orderId={}, sequence={}, type={}",
                    event.orderId(), event.sequence(), event.type(), e);
            throw e;
        }
    }
}