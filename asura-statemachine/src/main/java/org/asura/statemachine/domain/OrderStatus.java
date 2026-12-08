package org.asura.statemachine.domain;

import java.util.Optional;
import java.util.stream.Stream;

/**
 * 订单状态。状态机转移的源状态与目标状态。
 */
public enum OrderStatus {

    CREATED("已创建"),
    PAID("已支付"),
    SHIPPED("已发货"),
    DELIVERED("已送达"),
    COMPLETED("已完成"),
    CANCELLED("已取消"),
    REFUNDED("已退款");

    private final String description;

    OrderStatus(String description) {
        this.description = description;
    }

    public String getDescription() {
        return description;
    }

    /**
     * 按名称解析，大小写不敏感。找不到时返回空，交给调用方决定报错方式（不要用异常做判断）。
     */
    public static Optional<OrderStatus> parse(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        String normalized = value.trim();
        return Stream.of(values())
                .filter(status -> status.name().equalsIgnoreCase(normalized))
                .findFirst();
    }
}