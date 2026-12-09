package org.asura.rocketmq.service;

import java.util.concurrent.atomic.AtomicInteger;
import org.apache.rocketmq.client.exception.MQBrokerException;
import org.apache.rocketmq.client.exception.MQClientException;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.common.message.Message;
import org.apache.rocketmq.remoting.exception.RemotingException;
import org.asura.rocketmq.config.RocketMqProperties;
import org.asura.rocketmq.domain.ParcelTrace;
import org.asura.rocketmq.domain.PublishReceipt;
import org.asura.rocketmq.support.MessageTags;
import org.asura.rocketmq.support.TraceCodec;
import org.asura.rocketmq.support.WaybillQueueSelector;
import org.asura.rocketmq.support.exception.TracePublishException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 发运单轨迹。
 *
 * <p>三条约定决定了消息在 RocketMQ 里的形态：</p>
 * <ol>
 *   <li><b>显式指定队列</b>：用 {@link WaybillQueueSelector} 把同一运单固定到同一队列，
 *       否则 broker 的「顺序投递」对同一运单毫无意义。</li>
 *   <li><b>key 用运单号</b>：控制台和 {@code mqadmin queryMsgByKey} 能按运单号反查，
 *       排查「这条运单到底发没发出去」时不用翻业务库。</li>
 *   <li><b>同步发送且只认 SEND_OK</b>：异步发送失败只能打日志；
 *       {@code SEND_OK} 以外的状态码（FLUSH_DISK_TIMEOUT 等）也要当失败抛出，
 *       调用方才能重试。</li>
 * </ol>
 */
@Service
public class ParcelTracePublisher {

    private static final Logger log = LoggerFactory.getLogger(ParcelTracePublisher.class);

    private final DefaultMQProducer producer;
    private final RocketMqProperties properties;
    private final TraceCodec codec;
    private final AtomicInteger published = new AtomicInteger();

    public ParcelTracePublisher(DefaultMQProducer producer, RocketMqProperties properties, TraceCodec codec) {
        this.producer = producer;
        this.properties = properties;
        this.codec = codec;
    }

    /** 发一条正常轨迹（tag=TRACE），按运单号顺序入队。 */
    public PublishReceipt publishTrace(ParcelTrace trace) {
        return send(trace, MessageTags.TRACE, 0);
    }

    /** 发一条异常告警（tag=ALERT），由告警消费者并发消费。 */
    public PublishReceipt publishAlert(ParcelTrace trace) {
        return send(trace, MessageTags.ALERT, 0);
    }

    /**
     * 发一条超时提醒（tag=REMINDER），延迟 {@code reminderDelayLevel} 后才可见。
     *
     * <p>延迟消息替代「定时扫表」：提醒本身也走同一条消息链路，
     * 重启、扩容都不会丢，也不需要额外的调度器。</p>
     */
    public PublishReceipt publishReminder(ParcelTrace trace) {
        return send(trace, MessageTags.REMINDER, properties.reminderDelayLevel());
    }

    public int publishedCount() {
        return published.get();
    }

    public void resetCounters() {
        published.set(0);
    }

    private PublishReceipt send(ParcelTrace trace, String tag, int delayLevel) {
        Message message = new Message(properties.traceTopic(), tag, trace.waybillNo(), codec.encode(trace));
        if (delayLevel > 0) {
            message.setDelayTimeLevel(delayLevel);
        }
        try {
            SendResult result = producer.send(message, WaybillQueueSelector.INSTANCE, trace.waybillNo());
            if (result.getSendStatus() != SendStatus.SEND_OK) {
                throw new TracePublishException("broker 未确认写入: status=" + result.getSendStatus()
                        + ", waybillNo=" + trace.waybillNo() + ", tag=" + tag);
            }
            published.incrementAndGet();
            log.debug("轨迹已发送: waybillNo={}, sequence={}, tag={}, queueId={}, offset={}",
                    trace.waybillNo(), trace.sequence(), tag,
                    result.getMessageQueue().getQueueId(), result.getQueueOffset());
            return new PublishReceipt(result.getMsgId(),
                    result.getMessageQueue().getQueueId(), result.getQueueOffset());
        } catch (InterruptedException e) {
            // 恢复中断标记，让上层（如 Web 容器的取消逻辑）知道线程被打断过
            Thread.currentThread().interrupt();
            throw new TracePublishException("发送轨迹被中断: waybillNo=" + trace.waybillNo(), e);
        } catch (MQClientException | RemotingException | MQBrokerException e) {
            throw new TracePublishException("发送轨迹失败: waybillNo=" + trace.waybillNo()
                    + ", tag=" + tag + ", namesrv=" + properties.namesrvAddr(), e);
        }
    }
}
