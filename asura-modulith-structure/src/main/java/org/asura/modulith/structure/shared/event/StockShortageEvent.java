package org.asura.modulith.structure.shared.event;

/**
 * 库存没能锁定，下单失败。
 *
 * <p>{@code cause} 是库存模块给出的业务原因（"库存不足" / "商品不存在" / "数量非法"），订单模块直接写进
 * {@code reject_reason}。事件带原因而不是只带数量：数量说不清"为什么"，补录商品和真的缺货在客服那里
 * 是完全不同的两件事。
 *
 * @param orderId   订单号
 * @param productId 商品号
 * @param requested 想要的数量
 * @param available 实际可用数量
 * @param cause     业务原因，为 {@code null} 时订单侧按"库存不足"处理
 */
public record StockShortageEvent(long orderId, long productId, int requested, int available, String cause) {
}