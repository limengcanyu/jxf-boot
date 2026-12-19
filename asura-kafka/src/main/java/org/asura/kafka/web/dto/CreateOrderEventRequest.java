package org.asura.kafka.web.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

/**
 * 下单请求。
 *
 * @param orderId  为空时由服务端生成
 * @param itemName 商品名
 * @param quantity 件数，必须大于 0
 * @param amount   金额
 */
public record CreateOrderEventRequest(
        String orderId,
        @NotBlank String itemName,
        @Min(1) int quantity,
        @NotNull @DecimalMin("0.01") BigDecimal amount) {
}
