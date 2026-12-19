package org.asura.postgresql.web.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import org.asura.postgresql.domain.Address;

/**
 * 新建公司的入参。
 *
 * <p>用 record + Bean Validation：字段约束写在组件上，Spring 会在进入 Controller 前校验，
 * 不合法直接 400，业务代码不用再写一堆 if 判空。</p>
 */
public record CreateCompanyRequest(
        @NotBlank(message = "公司名称不能为空")
        @Size(max = 100, message = "公司名称最长 100 字")
        String name,

        @NotBlank(message = "行业不能为空")
        @Size(max = 50)
        String industry,

        @NotNull(message = "薪酬预算不能为空")
        @DecimalMin(value = "0.00", message = "薪酬预算不能为负")
        @Digits(integer = 12, fraction = 2, message = "薪酬预算最多 12 位整数、2 位小数")
        BigDecimal salaryBudget,

        Address address) {
}