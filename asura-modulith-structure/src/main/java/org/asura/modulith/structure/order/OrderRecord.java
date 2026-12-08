package org.asura.modulith.structure.order;

/**
 * 订单记录。
 *
 * @param id           订单号
 * @param userId       下单用户
 * @param productId    商品号
 * @param quantity     数量
 * @param status       状态
 * @param rejectReason 拒绝原因（仅 REJECTED 有值）
 */
public record OrderRecord(long id, long userId, long productId, int quantity,
                          OrderStatus status, String rejectReason) {
}
