package org.asura.mybatisplus.druid.multi.datasource.service.dto;

import java.util.List;

import org.asura.mybatisplus.druid.multi.datasource.domain.OrderItem;

/**
 * 下单命令。金额不由调用方提供，由订单行算出。
 */
public record CreateOrderCommand(String orderNo, Long userId, Long companyId, List<OrderItem> items) {

    public CreateOrderCommand {
        if (orderNo == null || orderNo.isBlank()) {
            throw new IllegalArgumentException("orderNo 不能为空");
        }
        if (userId == null || companyId == null) {
            throw new IllegalArgumentException("userId 与 companyId 不能为空");
        }
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("items 不能为空");
        }
        items = List.copyOf(items);
    }
}
