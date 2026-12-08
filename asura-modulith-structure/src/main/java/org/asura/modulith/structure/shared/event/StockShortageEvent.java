package org.asura.modulith.structure.shared.event;

/**
 * 库存不足，下单失败。
 *
 * @param orderId   订单号
 * @param productId 商品号
 * @param requested 想要的数量
 * @param available 实际可用数量
 */
public record StockShortageEvent(long orderId, long productId, int requested, int available) {
}
