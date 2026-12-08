package org.asura.ddd.structure.inventory.web.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;

/** 新建商品库存请求。 */
public record CreateStockRequest(
        @NotBlank(message = "商品 ID 不能为空") String productId,
        @NotBlank(message = "商品名称不能为空") String productName,
        @NotNull(message = "单价不能为空") @PositiveOrZero(message = "单价不能为负数") BigDecimal unitPrice,
        @NotNull(message = "库存不能为空") @Min(value = 0, message = "库存不能为负数") Integer quantity) {
}
