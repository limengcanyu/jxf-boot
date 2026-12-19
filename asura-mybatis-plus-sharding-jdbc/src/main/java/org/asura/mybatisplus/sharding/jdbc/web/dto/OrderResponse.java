package org.asura.mybatisplus.sharding.jdbc.web.dto;

import java.math.BigDecimal;
import java.time.Instant;

import org.asura.mybatisplus.sharding.jdbc.domain.Order;

public record OrderResponse(Long id,
                            String orderNo,
                            Long userId,
                            BigDecimal amount,
                            String status,
                            Instant createdAt) {

    public static OrderResponse from(Order order) {
        return new OrderResponse(order.id(), order.orderNo(), order.userId(), order.amount(),
                order.status().name(), order.createdAt());
    }
}
