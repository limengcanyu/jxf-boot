package org.asura.ddd.structure.order.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** 下单请求里的一行。 */
public record OrderLineRequest(
        @NotBlank(message = "商品 ID 不能为空") String productId,
        @NotNull(message = "数量不能为空") @Positive(message = "数量必须为正数") Integer quantity) {
}
