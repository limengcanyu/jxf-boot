package org.asura.pulsar.listener;

import org.apache.pulsar.client.api.SubscriptionType;
import org.apache.pulsar.common.schema.SchemaType;
import org.asura.pulsar.domain.OrderEvent;
import org.asura.pulsar.service.AuditTrail;
import org.springframework.pulsar.annotation.PulsarListener;
import org.springframework.pulsar.listener.AckMode;
import org.springframework.stereotype.Component;

/**
 * 审计消费者：与记账消费者听同一个 topic，但订阅名不同，因此各自维护游标、各自收到全量消息。
 *
 * <p>{@code subscriptionType = Exclusive}：只允许一个消费者实例，天然保序。
 * 审计场景下"顺序"比"吞吐"重要，硬要水平扩展就得自己处理乱序拼接，得不偿失。</p>
 *
 * <p>它不配置 {@code pulsarConsumerErrorHandler}：审计写失败（比如本地缓冲满了）宁可卡住
 * 让位点不推进，也不能把事件丢进死信——审计缺一条，事后就无法证明发生了什么。</p>
 */
@Component
public class AuditListener {

    private final AuditTrail auditTrail;

    public AuditListener(AuditTrail auditTrail) {
        this.auditTrail = auditTrail;
    }

    @PulsarListener(
            id = "audit-listener",
            topics = "${asura.pulsar.order-topic}",
            subscriptionName = "${asura.pulsar.audit-subscription}",
            subscriptionType = SubscriptionType.Exclusive,
            schemaType = SchemaType.JSON,
            ackMode = AckMode.RECORD,
            autoStartup = "${asura.pulsar.listener.auto-startup:true}")
    public void onOrderEvent(OrderEvent event) {
        auditTrail.append(event);
    }
}