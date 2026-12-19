package org.asura.modulith.structure.inventory;

/**
 * 一次扣减尝试的结果。
 *
 * <p>{@code cause} 是失败的<b>业务原因</b>（"库存不足" / "商品不存在" / "数量非法"），成功时为 {@code null}。
 * 用字段而不是异常表达原因，原因才能被订单模块原样写进 {@code reject_reason}；
 * 靠异常的话监听器只能把它当成技术故障留在注册表里，订单永远停在 PENDING。
 *
 * @param reserved  是否成功
 * @param available 失败时的可用数量，用于构造"库存不足"的原因
 * @param cause     失败的业务原因，成功时为 {@code null}
 */
public record StockReservation(boolean reserved, int available, String cause) {

    public static StockReservation reserved(int quantity) {
        return new StockReservation(true, quantity, null);
    }

    public static StockReservation shortage(int available, String cause) {
        return new StockReservation(false, available, cause);
    }
}