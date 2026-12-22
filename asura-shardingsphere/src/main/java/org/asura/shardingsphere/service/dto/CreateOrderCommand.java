package org.asura.shardingsphere.service.dto;

import java.math.BigDecimal;

import org.asura.shardingsphere.domain.Order;

/**
 * 下单入参。
 *
 * <p>入参自己校验一遍，不指望调用方（HTTP 那层有 {@code @Valid}，但内部调用与服务测试没有）：
 * 分库键 {@code userId} 必须为正——负数会被 ShardingSphere 拼成 {@code ds_-1} 报
 * {@code No sharding database route info}；金额上限与 {@code DECIMAL(12,2)} 对齐。</p>
 */
public record CreateOrderCommand(String orderNo, Long userId, BigDecimal amount) {

    public CreateOrderCommand {
        if (orderNo == null || orderNo.isBlank()) {
            throw new IllegalArgumentException("orderNo 不能为空");
        }
        if (userId == null || userId <= 0) {
            throw new IllegalArgumentException("userId 必须为正数，它是分库键");
        }
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("amount 必须大于 0");
        }
        if (amount.compareTo(Order.AMOUNT_LIMIT) >= 0) {
            throw new IllegalArgumentException("amount 超出范围：最多 10 位整数 + 2 位小数，收到的是 "
                    + amount.toPlainString());
        }
    }
}
