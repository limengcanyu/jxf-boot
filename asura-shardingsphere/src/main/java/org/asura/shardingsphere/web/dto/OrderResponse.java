package org.asura.shardingsphere.web.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import org.asura.shardingsphere.domain.Order;

/**
 * 订单响应体。
 */
public record OrderResponse(Long id, Long userId, String orderNo, BigDecimal amount, String status,
                            LocalDateTime createdAt) {

    public static OrderResponse from(Order order) {
        return new OrderResponse(order.id(), order.userId(), order.orderNo(), order.amount(),
                order.status().name(), order.createdAt());
    }
}
