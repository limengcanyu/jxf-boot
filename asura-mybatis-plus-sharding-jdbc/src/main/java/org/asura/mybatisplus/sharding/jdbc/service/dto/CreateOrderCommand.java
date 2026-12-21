package org.asura.mybatisplus.sharding.jdbc.service.dto;

import java.math.BigDecimal;

import org.asura.mybatisplus.sharding.jdbc.domain.Order;

/**
 * 下单命令。{@code userId} 是分库键，{@code orderNo} 是业务唯一键。
 *
 * <p>金额上限与物理列 {@code amount DECIMAL(12,2)} 对齐：10 位整数 + 2 位小数。
 * 以前不校验，{@code 999999999999.99} 会一路走到 MySQL 才报 {@code Out of range value for column 'amount'}，
 * 对外是 500——而这是调用方自己就能改的输入。</p>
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
        if (amount.compareTo(Order.AMOUNT_LIMIT) >= 0) {
            throw new IllegalArgumentException("amount 超出范围：最多 10 位整数 + 2 位小数，收到的是 " + amount.toPlainString());
        }
    }
}
