package org.asura.mybatisplus.druid.multi.datasource.web.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record OrderItemRequest(

        @NotBlank(message = "productName 不能为空")
        @Size(max = 128, message = "productName 不能超过 128 个字符")
        String productName,

        @Min(value = 1, message = "quantity 必须大于 0")
        int quantity,

        @NotNull(message = "price 不能为空")
        @DecimalMin(value = "0.00", message = "price 不能为负数")
        @Digits(integer = 10, fraction = 2, message = "price 最多 10 位整数、2 位小数（DECIMAL(12,2)）")
        BigDecimal price) {
}
