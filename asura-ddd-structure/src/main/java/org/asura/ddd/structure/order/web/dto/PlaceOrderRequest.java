package org.asura.ddd.structure.order.web.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * 下单请求。
 * <p>
 * 没有单价与总金额字段：金额由服务端根据库存里的价格算，
 * 请求里带价格等于把定价权交给客户端。
 */
public record PlaceOrderRequest(
        @NotBlank(message = "下单人不能为空") String userId,
        @NotNull(message = "收货地址不能为空") @Valid ShippingAddressRequest shippingAddress,
        @NotEmpty(message = "订单至少要有一个商品") @Valid List<OrderLineRequest> items) {
}
