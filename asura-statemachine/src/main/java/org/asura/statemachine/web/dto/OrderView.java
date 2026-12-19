package org.asura.statemachine.web.dto;

import org.asura.statemachine.domain.Order;

import java.time.Instant;

/**
 * 订单视图。状态同时给出代码和中文描述，客户端不需要再内置一份状态字典。
 */
public record OrderView(
        String orderId,
        String orderNo,
        String status,
        String statusDescription,
        String createdBy,
        String remark,
        Instant createdAt,
        Instant updatedAt) {

    public static OrderView from(Order order) {
        return new OrderView(
                order.orderId(),
                order.orderNo(),
                order.status().name(),
                order.status().getDescription(),
                order.createdBy(),
                order.remark(),
                order.createdAt(),
                order.updatedAt());
    }
}