package org.asura.modulith.structure.inventory;

/**
 * 一次扣减尝试的结果。
 *
 * @param reserved  是否成功
 * @param available 失败时的可用数量，用于构造"库存不足"的原因
 */
public record StockReservation(boolean reserved, int available) {
}
