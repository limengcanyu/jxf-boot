package org.asura.statemachine.domain;

import java.time.Instant;

/**
 * 订单聚合。状态只在订单上保存一份：状态机里的状态是"推导结果"，订单行是"事实"。
 * 用 record 保证不可变，状态变更通过 {@link #withStatus} 返回新实例，避免"两个地方改同一个对象"。
 */
public record Order(
        String orderId,
        String orderNo,
        OrderStatus status,
        String createdBy,
        String remark,
        Instant createdAt,
        Instant updatedAt) {

    public Order withStatus(OrderStatus newStatus, Instant at) {
        return new Order(orderId, orderNo, newStatus, createdBy, remark, createdAt, at);
    }
}