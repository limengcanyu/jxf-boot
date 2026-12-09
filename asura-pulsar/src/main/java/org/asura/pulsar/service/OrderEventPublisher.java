package org.asura.pulsar.service;

import java.util.concurrent.atomic.AtomicInteger;
import org.apache.pulsar.client.api.MessageId;
import org.apache.pulsar.client.api.Schema;
import org.asura.pulsar.config.PulsarTopics;
import org.asura.pulsar.domain.OrderEvent;
import org.asura.pulsar.support.exception.OrderPublishException;
import org.springframework.pulsar.PulsarException;
import org.springframework.pulsar.core.PulsarTemplate;
import org.springframework.stereotype.Service;

/**
 * 发订单事件。
 *
 * <p>三个细节决定了消息在 Pulsar 里的形态：</p>
 * <ol>
 *   <li><b>schema 显式给 JSON</b>：默认是 BYTES，消费端拿到的会是 byte[]。显式声明后
 *       生产端和消费端共用同一份结构定义，字段改名会在编译/启动期暴露而不是在运行时。</li>
 *   <li><b>key 用订单号</b>：同一 key 的消息会落到同一个消费者，配合 Key_Shared 订阅
 *       才能既并发又保序。</li>
 *   <li><b>同步发送并让异常冒出去</b>：异步发送失败只能打日志，业务方永远不知道消息丢了。</li>
 * </ol>
 */
@Service
public class OrderEventPublisher {

    private final PulsarTemplate<OrderEvent> template;
    private final PulsarTopics topics;
    private final AtomicInteger published = new AtomicInteger();

    public OrderEventPublisher(PulsarTemplate<OrderEvent> template, PulsarTopics topics) {
        this.template = template;
        this.topics = topics;
    }

    /**
     * 发送一个订单事件。
     *
     * @return broker 返回的消息 id，可用来在 broker 侧定位这条消息
     * @throws OrderPublishException broker 不可达或写入失败
     */
    public MessageId publish(OrderEvent event) {
        try {
            MessageId messageId = template.newMessage(event)
                    .withTopic(topics.orderTopic())
                    .withSchema(Schema.JSON(OrderEvent.class))
                    .withMessageCustomizer(messageBuilder -> messageBuilder.key(event.orderId()))
                    .send();
            published.incrementAndGet();
            return messageId;
        } catch (PulsarException e) {
            throw new OrderPublishException("发布订单事件失败: orderId=" + event.orderId()
                    + ", sequence=" + event.sequence(), e);
        }
    }

    public int publishedCount() {
        return published.get();
    }

    public void resetCounters() {
        published.set(0);
    }
}