package org.asura.sse.web.dto;

import org.asura.sse.domain.OrderStatusEvent;

import java.time.Instant;

/**
 * 订单视图。
 */
public record OrderView(String orderNo, String status, String remark, Instant updatedAt) {

    public static OrderView from(OrderStatusEvent event) {
        return new OrderView(event.orderNo(), event.status(), event.remark(), event.updatedAt());
    }
}