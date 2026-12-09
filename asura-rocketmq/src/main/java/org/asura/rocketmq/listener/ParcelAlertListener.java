package org.asura.rocketmq.listener;

import java.util.List;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyContext;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.consumer.listener.MessageListenerConcurrently;
import org.apache.rocketmq.common.message.MessageExt;
import org.asura.rocketmq.domain.AlertKind;
import org.asura.rocketmq.domain.ParcelTrace;
import org.asura.rocketmq.domain.ReceivedAlert;
import org.asura.rocketmq.service.AlertInbox;
import org.asura.rocketmq.support.MessageTags;
import org.asura.rocketmq.support.TraceCodec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 告警消费者：并发消费，一个监听器收两个标签。
 *
 * <p>订阅表达式是 {@code ALERT || REMINDER}，过滤在 broker 端完成，
 * TRACE 消息根本不会投到这个消费组。收到后按 {@code tags} 分流：
 * 异常告警要立刻推送，超时提醒是延迟消息到点后才出现。</p>
 *
 * <p>并发消费失败返回 {@code RECONSUME_LATER}，broker 按退避表重投（默认 16 次后进死信）。
 * 这里显式把下次重投的延迟级别压到 3（10 秒），默认的退避第一次只等 10 秒、之后指数增长，
 * 对告警来说「10 秒后重试」比「一分钟后重试」更合理。</p>
 */
@Component
public class ParcelAlertListener implements MessageListenerConcurrently {

    private static final Logger log = LoggerFactory.getLogger(ParcelAlertListener.class);

    /** 重投延迟级别 3 = 10 秒。级别表见 README「延迟消息」一节。 */
    private static final int RESEND_DELAY_LEVEL = 3;

    private final TraceCodec codec;
    private final AlertInbox inbox;

    public ParcelAlertListener(TraceCodec codec, AlertInbox inbox) {
        this.codec = codec;
        this.inbox = inbox;
    }

    @Override
    public ConsumeConcurrentlyStatus consumeMessage(List<MessageExt> messages, ConsumeConcurrentlyContext context) {
        context.setDelayLevelWhenNextConsume(RESEND_DELAY_LEVEL);
        for (MessageExt raw : messages) {
            try {
                AlertKind kind = AlertKind.valueOf(raw.getTags());
                ParcelTrace trace = codec.decode(raw);
                inbox.record(new ReceivedAlert(kind, trace.waybillNo(),
                        describe(trace), raw.getMsgId(), raw.getBornTimestamp(), System.currentTimeMillis()));
                log.info("告警已收: kind={}, waybillNo={}, sequence={}, delayMs={}",
                        kind, trace.waybillNo(), trace.sequence(),
                        System.currentTimeMillis() - raw.getBornTimestamp());
            } catch (RuntimeException e) {
                log.error("处理告警失败，稍后重投: msgId={}, tags={}", raw.getMsgId(), raw.getTags(), e);
                return ConsumeConcurrentlyStatus.RECONSUME_LATER;
            }
        }
        return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
    }

    private static String describe(ParcelTrace trace) {
        return trace.status() + " @" + trace.location() + " (#" + trace.sequence() + ")";
    }

    /** 供测试与运维确认订阅表达式没被改错。 */
    public static String subscription() {
        return MessageTags.ALERT_SUBSCRIPTION;
    }
}
