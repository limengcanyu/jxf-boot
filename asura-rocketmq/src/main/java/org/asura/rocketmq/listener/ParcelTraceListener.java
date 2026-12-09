package org.asura.rocketmq.listener;

import java.util.List;
import org.apache.rocketmq.client.consumer.listener.ConsumeOrderlyContext;
import org.apache.rocketmq.client.consumer.listener.ConsumeOrderlyStatus;
import org.apache.rocketmq.client.consumer.listener.MessageListenerOrderly;
import org.apache.rocketmq.common.message.MessageExt;
import org.asura.rocketmq.domain.ParcelTrace;
import org.asura.rocketmq.service.TraceProjection;
import org.asura.rocketmq.support.TraceCodec;
import org.asura.rocketmq.support.exception.TraceDecodeException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 轨迹消费者：顺序消费。
 *
 * <p>为什么必须是 {@link MessageListenerOrderly} 而不是并发监听器：
 * 「已签收」之后又来「派送中」在业务上是错的，并发消费下这两条消息可能被两个线程同时处理，
 * 库里最终状态就取决于谁后写。顺序监听器保证同一队列单线程、按 offset 顺序处理，
 * 同一个运单的轨迹天然有序。</p>
 *
 * <p>失败处理分两类，这是顺序消费里最容易被忽略的地方：</p>
 * <ul>
 *   <li>可重试失败（依赖的库/服务临时不可用）返回
 *       {@code SUSPEND_CURRENT_QUEUE_A_MOMENT}，broker 会暂停当前队列一小会儿再投同一条消息。
 *       <b>不能返回 SUCCESS</b>：那样等于把消息吞了，队列还会继续往后走。</li>
 *   <li>毒消息（body 解析不出来）重试多少次都不会成功，返回 SUSPEND 只会把整条队列堵死。
 *       这里直接记错误日志并跳过，生产上应配合 {@code %DLQ%} 告警人工处理。</li>
 * </ul>
 */
@Component
public class ParcelTraceListener implements MessageListenerOrderly {

    private static final Logger log = LoggerFactory.getLogger(ParcelTraceListener.class);

    private final TraceCodec codec;
    private final TraceProjection projection;

    public ParcelTraceListener(TraceCodec codec, TraceProjection projection) {
        this.codec = codec;
        this.projection = projection;
    }

    @Override
    public ConsumeOrderlyStatus consumeMessage(List<MessageExt> messages, ConsumeOrderlyContext context) {
        for (MessageExt raw : messages) {
            try {
                ParcelTrace trace = codec.decode(raw);
                if (projection.apply(trace)) {
                    log.info("轨迹已入时间线: waybillNo={}, sequence={}, status={}, queueId={}, offset={}",
                            trace.waybillNo(), trace.sequence(), trace.status(),
                            raw.getQueueId(), raw.getQueueOffset());
                } else {
                    log.info("重复轨迹已忽略: waybillNo={}, sequence={}, msgId={}",
                            trace.waybillNo(), trace.sequence(), raw.getMsgId());
                }
            } catch (TraceDecodeException e) {
                log.error("毒消息，跳过以免阻塞整条队列: msgId={}, queueId={}", raw.getMsgId(), raw.getQueueId(), e);
            } catch (RuntimeException e) {
                log.error("处理轨迹失败，挂起当前队列稍后重试: msgId={}, queueId={}", raw.getMsgId(), raw.getQueueId(), e);
                return ConsumeOrderlyStatus.SUSPEND_CURRENT_QUEUE_A_MOMENT;
            }
        }
        return ConsumeOrderlyStatus.SUCCESS;
    }
}
