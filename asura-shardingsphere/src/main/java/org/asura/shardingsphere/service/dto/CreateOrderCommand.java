package org.asura.shardingsphere.service.dto;

import java.math.BigDecimal;

/**
 * 下单入参。
 */
public record CreateOrderCommand(String orderNo, Long userId, BigDecimal amount) {
}
