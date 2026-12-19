package org.asura.rabbitmq.web.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

/**
 * 下单入参。
 *
 * @param itemName 商品名
 * @param quantity 数量，必须大于 0
 * @param amount   金额
 */
public record CreateOrderRequest(
        @NotBlank(message = "商品名不能为空") String itemName,
        @Min(value = 1, message = "数量至少为 1") int quantity,
        @NotNull(message = "金额不能为空") @DecimalMin(value = "0.00", message = "金额不能为负") BigDecimal amount) {
}
