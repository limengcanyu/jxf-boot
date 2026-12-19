package org.asura.pulsar.web.dto;

/**
 * 发布结果。
 *
 * @param topic    写入的 topic
 * @param key      消息 key（订单号），决定同一订单落在哪个消费者
 * @param messageId broker 返回的消息 id，排障时用它去 broker 侧定位
 */
public record PublishResultResponse(String topic, String key, String messageId) {
}