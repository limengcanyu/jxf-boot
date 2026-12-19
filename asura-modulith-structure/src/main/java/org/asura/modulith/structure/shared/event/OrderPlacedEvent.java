package org.asura.modulith.structure.shared.event;

/**
 * 订单已创建（待扣库存）。
 * <p>
 * 事件只带"下游做判断所需的最小信息"，不带实体本身：带实体就等于把订单模块的模型
 * 变成所有订阅方的编译期依赖，改一个字段全链路重编。
 *
 * @param orderId   订单号
 * @param userId    下单用户
 * @param productId 商品号
 * @param quantity  数量
 */
public record OrderPlacedEvent(long orderId, long userId, long productId, int quantity) {
}
