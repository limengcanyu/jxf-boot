package org.asura.postgresql.web.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import org.asura.postgresql.domain.Address;

/**
 * 更新公司的入参：字段可为 null，表示"这个字段不动"。
 *
 * <p>但"不动"不等于"可以清空"：name / industry 是创建时的必填项，更新时若是非 null 值，
 * 就必须和创建一样不是空白。只加 {@code @Size(max)} 会让 {@code PUT {"name":""}} 返回 200，
 * 把必填字段清成空串，进而在行业统计里多出一个空行业、并让两条空名公司撞同名唯一索引。
 * 这里用 {@code @Pattern} 而不是 {@code @NotBlank}：{@code @Pattern} 对 null 放行（表示不改），
 * 只拒绝空串和纯空白。</p>
 */
public record UpdateCompanyRequest(
        @Size(max = 100)
        @Pattern(regexp = "(?s).*\\S.*", message = "公司名称不能为空白")
        String name,

        @Size(max = 50)
        @Pattern(regexp = "(?s).*\\S.*", message = "行业不能为空白")
        String industry,

        @DecimalMin(value = "0.00", message = "薪酬预算不能为负")
        @Digits(integer = 12, fraction = 2)
        BigDecimal salaryBudget,

        Address address) {
}