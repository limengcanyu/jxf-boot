package org.asura.modulith.structure.order.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * 下单请求。
 * <p>
 * 用包装类型而不是 {@code long}/{@code int}：Boot 4 的 Jackson 默认
 * {@code FAIL_ON_NULL_FOR_PRIMITIVES=true}，缺字段时会报"无法把 null 映射为基本类型"，
 * 报错位置和真实原因差得很远。
 */
public record PlaceOrderRequest(
        @NotNull(message = "userId 不能为空") @Positive(message = "userId 必须为正数") Long userId,
        @NotNull(message = "productId 不能为空") @Positive(message = "productId 必须为正数") Long productId,
        @NotNull(message = "quantity 不能为空") @Min(value = 1, message = "quantity 至少为 1") Integer quantity) {
}
