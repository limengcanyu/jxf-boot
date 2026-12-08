package org.asura.sse.web.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.asura.sse.domain.OrderStatus;

/**
 * 改订单状态的请求。
 * <p>
 * {@code status} 用枚举：写错值会被 Jackson 直接拒成 400，不用在业务里再校验一次。
 */
public record UpdateOrderStatusRequest(
        @NotNull(message = "状态不能为空")
        OrderStatus status,
        @Size(max = 200, message = "备注不能超过 200 字符")
        String remark) {
}