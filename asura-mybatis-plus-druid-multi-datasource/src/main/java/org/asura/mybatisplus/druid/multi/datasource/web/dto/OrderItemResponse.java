package org.asura.mybatisplus.druid.multi.datasource.web.dto;

import java.math.BigDecimal;

import org.asura.mybatisplus.druid.multi.datasource.domain.OrderItem;

public record OrderItemResponse(String productName, int quantity, BigDecimal price, BigDecimal subtotal) {

    public static OrderItemResponse from(OrderItem item) {
        return new OrderItemResponse(item.productName(), item.quantity(), item.price(), item.subtotal());
    }
}
