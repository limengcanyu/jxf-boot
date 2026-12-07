package org.asura.rabbitmq.domain;

/**
 * 库存处理结果。
 *
 * @param orderId   订单号
 * @param success   是否成功
 * @param detail    失败原因或成功说明
 */
public record StockResult(String orderId, boolean success, String detail) {
}
