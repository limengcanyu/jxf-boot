package org.asura.mybatisplus.druid.multi.datasource.web.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record OrderItemRequest(

        @NotBlank(message = "productName 不能为空")
        String productName,

        @Min(value = 1, message = "quantity 必须大于 0")
        int quantity,

        @NotNull(message = "price 不能为空")
        @DecimalMin(value = "0.00", message = "price 不能为负数")
        BigDecimal price) {
}
