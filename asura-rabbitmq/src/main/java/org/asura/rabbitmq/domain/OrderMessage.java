package org.asura.rabbitmq.domain;

import java.math.BigDecimal;

/**
 * 订单创建事件：订单服务发给库存服务的消息体。
 *
 * <p>消息体只放消费方需要的字段，不要直接把数据库实体发出去——实体一改字段，
 * 老版本消费者就反序列化失败。</p>
 */
public record OrderMessage(String orderId, String itemName, int quantity, BigDecimal amount) {
}
