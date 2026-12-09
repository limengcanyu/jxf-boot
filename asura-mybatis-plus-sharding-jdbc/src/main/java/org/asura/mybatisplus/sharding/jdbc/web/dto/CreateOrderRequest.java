package org.asura.mybatisplus.sharding.jdbc.web.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import org.asura.mybatisplus.sharding.jdbc.service.dto.CreateOrderCommand;

public record CreateOrderRequest(

        @NotBlank(message = "orderNo 不能为空")
        String orderNo,

        @NotNull(message = "userId 不能为空")
        @Positive(message = "userId 必须为正数")
        Long userId,

        @NotNull(message = "amount 不能为空")
        @DecimalMin(value = "0.01", message = "amount 必须大于 0")
        BigDecimal amount) {

    public CreateOrderCommand toCommand() {
        return new CreateOrderCommand(orderNo, userId, amount);
    }
}
