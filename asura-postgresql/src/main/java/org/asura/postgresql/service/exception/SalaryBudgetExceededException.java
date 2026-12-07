package org.asura.postgresql.service.exception;

import java.math.BigDecimal;

/**
 * 目标公司的薪酬预算装不下这名员工。REST 层映射为 409。
 */
public class SalaryBudgetExceededException extends RuntimeException {

    public SalaryBudgetExceededException(Long companyId, BigDecimal budget, BigDecimal salary) {
        super("公司薪酬预算不足: companyId=" + companyId + ", 预算=" + budget + ", 员工薪资=" + salary);
    }
}