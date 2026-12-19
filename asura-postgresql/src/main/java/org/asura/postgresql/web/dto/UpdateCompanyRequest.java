package org.asura.postgresql.web.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import org.asura.postgresql.domain.Address;

/**
 * 更新公司的入参：字段可为 null，表示"这个字段不动"。
 */
public record UpdateCompanyRequest(
        @Size(max = 100)
        String name,

        @Size(max = 50)
        String industry,

        @DecimalMin(value = "0.00", message = "薪酬预算不能为负")
        @Digits(integer = 12, fraction = 2)
        BigDecimal salaryBudget,

        Address address) {
}