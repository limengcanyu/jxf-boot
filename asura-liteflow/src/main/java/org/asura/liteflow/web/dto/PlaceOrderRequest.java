package org.asura.liteflow.web.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 下单请求。只收用户真的能填的字段，订单号、金额、轨迹都由服务端生成。
 * <p>
 * quantity 与 vip 用包装类型，不用 {@code int}/{@code boolean}：Boot 4 用的 Jackson 3 默认
 * {@code FAIL_ON_NULL_FOR_PRIMITIVES}，请求体里少一个原始类型字段就会整体报"无法解析"，
 * 提示指向 JSON 而不是"缺字段"。包装类型 + {@code @NotNull} 才能给出准确的字段级提示。
 */
public record PlaceOrderRequest(
        @NotBlank(message = "skuId 不能为空")
        String skuId,

        @NotNull(message = "quantity 不能为空")
        @Min(value = 1, message = "数量至少为 1")
        @Max(value = 99, message = "单笔最多 99 件")
        Integer quantity,

        Boolean vip,

        @Size(max = 32, message = "优惠券码过长")
        String couponCode) {

    public boolean vipFlag() {
        return Boolean.TRUE.equals(vip);
    }
}