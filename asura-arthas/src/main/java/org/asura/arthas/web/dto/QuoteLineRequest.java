package org.asura.arthas.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

/**
 * 一行订单的入参。金额用"分"传整数，不用浮点：{@code 19.99} 在 JSON 里是 double，
 * 到了服务端就已经不是精确值了，宁可让调用方多乘一次 100。
 */
public record QuoteLineRequest(

        @NotBlank(message = "sku 不能为空")
        String sku,

        @PositiveOrZero(message = "unitPriceCents 不能为负")
        long unitPriceCents,

        @Positive(message = "quantity 必须大于 0")
        int quantity) {
}
