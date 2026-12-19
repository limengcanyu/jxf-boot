package org.asura.rocketmq.service;

import java.util.List;
import org.apache.rocketmq.client.producer.MessageQueueSelector;
import org.apache.rocketmq.common.message.Message;
import org.apache.rocketmq.common.message.MessageQueue;

/**
 * 按运单号把消息固定到同一个队列。
 *
 * <p>顺序消息只有一半在客户端：broker 端顺序投递只保证「同一队列内」有序，
 * 生产者如果随机选队列，同一运单的消息散落到 4 个队列，消费者仍然是乱序。
 * 所以发送时必须显式指定队列，并且这里的映射要稳定。</p>
 *
 * <p>{@code String.hashCode} 在同一 JVM 版本内是固定算法，可以直接用；
 * 这里取 {@code Math.floorMod} 是因为 hashCode 可能为负，取余会得到负下标。</p>
 */
public final class WaybillQueueSelector implements MessageQueueSelector {

    public static final WaybillQueueSelector INSTANCE = new WaybillQueueSelector();

    private WaybillQueueSelector() {
    }

    @Override
    public MessageQueue select(List<MessageQueue> queues, Message message, Object arg) {
        if (queues == null || queues.isEmpty()) {
            throw new IllegalStateException("broker 没有返回任何队列，无法选择顺序队列");
        }
        String waybillNo = String.valueOf(arg);
        return queues.get(Math.floorMod(waybillNo.hashCode(), queues.size()));
    }
}
