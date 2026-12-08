package org.asura.modulith.structure.shared.event;

/**
 * 库存已锁定。
 *
 * @param orderId 订单号
 */
public record StockReservedEvent(long orderId) {
}
