package org.asura.arthas.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

/**
 * 一行订单的入参。金额用"分"传整数，不用浮点：{@code 19.99} 在 JSON 里是 double，
 * 到了服务端就已经不是精确值了，宁可让调用方多乘一次 100。
 *
 * <p>{@code unitPriceCents} 用包装类型 {@code Long} 而不是 {@code long}：基本类型在字段缺失时
 * 会被 Jackson 填成 0，{@code @PositiveOrZero} 正好放行，结果是一份"0 元报价"静默返回给调用方。
 * 换成 {@code Long} + {@code @NotNull}，"没给价"才会变成 400。
 */
public record QuoteLineRequest(

        @NotBlank(message = "sku 不能为空")
        String sku,

        @NotNull(message = "unitPriceCents 不能为空")
        @PositiveOrZero(message = "unitPriceCents 不能为负")
        Long unitPriceCents,

        @Positive(message = "quantity 必须大于 0")
        int quantity) {
}