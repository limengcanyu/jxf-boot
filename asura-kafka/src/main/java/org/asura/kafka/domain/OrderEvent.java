package org.asura.kafka.domain;

import java.math.BigDecimal;

/**
 * 订单事件。
 *
 * @param orderId  订单号，同时作为消息 key，保证同一订单的事件进同一分区、按序处理
 * @param itemName 商品名
 * @param quantity 件数
 * @param amount   金额
 */
public record OrderEvent(String orderId, String itemName, int quantity, BigDecimal amount) {
}
