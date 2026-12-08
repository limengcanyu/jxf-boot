package org.asura.statemachine.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 创建订单请求：只接收"人能填的字段"。
 * 订单号必填且唯一；orderId、状态、时间戳一律由服务端生成，绝不从请求体里采纳。
 */
public record CreateOrderRequest(
        @NotBlank(message = "orderNo 不能为空")
        @Size(max = 64, message = "orderNo 长度不能超过 64")
        String orderNo,

        @Size(max = 64, message = "createdBy 长度不能超过 64")
        String createdBy,

        @Size(max = 200, message = "remark 长度不能超过 200")
        String remark) {
}