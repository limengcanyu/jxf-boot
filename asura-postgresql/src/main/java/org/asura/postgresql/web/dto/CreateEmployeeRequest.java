package org.asura.postgresql.web.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

/**
 * 入职入参。
 */
public record CreateEmployeeRequest(
        @NotBlank(message = "姓名不能为空") String name,
        @NotNull(message = "薪资不能为空") @DecimalMin("0.00") BigDecimal salary) {
}