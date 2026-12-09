package org.asura.mybatisplus.druid.multi.datasource.web.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import org.asura.mybatisplus.druid.multi.datasource.domain.Order;

public record OrderResponse(Long id,
                            String orderNo,
                            Long userId,
                            Long companyId,
                            BigDecimal amount,
                            String status,
                            List<OrderItemResponse> items,
                            Instant createdAt,
                            Integer version) {

    public static OrderResponse from(Order order) {
        return new OrderResponse(order.id(), order.orderNo(), order.userId(), order.companyId(),
                order.amount(), order.status().name(),
                order.items().stream().map(OrderItemResponse::from).toList(),
                order.createdAt(), order.version());
    }
}
