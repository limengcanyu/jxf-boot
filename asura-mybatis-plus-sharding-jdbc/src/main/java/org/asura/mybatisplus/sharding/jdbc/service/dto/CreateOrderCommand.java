package org.asura.mybatisplus.sharding.jdbc.service.dto;

import java.math.BigDecimal;

/**
 * 下单命令。{@code userId} 是分库键，{@code orderNo} 是业务唯一键。
 */
public record CreateOrderCommand(String orderNo, Long userId, BigDecimal amount) {

    public CreateOrderCommand {
        if (orderNo == null || orderNo.isBlank()) {
            throw new IllegalArgumentException("orderNo 不能为空");
        }
        if (userId == null || userId <= 0) {
            throw new IllegalArgumentException("userId 必须为正数");
        }
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("amount 必须大于 0");
        }
    }
}
