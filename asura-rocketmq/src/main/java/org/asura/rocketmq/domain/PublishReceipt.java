package org.asura.rocketmq.domain;

/**
 * 发送成功后的回执。
 *
 * <p>{@code queueId} 是验证顺序消息的关键：同一运单的消息必须落在同一个队列，
 * 才能被同一个消费线程按序处理。</p>
 */
public record PublishReceipt(String msgId, int queueId, long queueOffset) {
}
