package org.asura.postgresql.service.exception;

/**
 * 公司下还有员工，不允许删除。REST 层映射为 409。
 */
public class CompanyHasEmployeesException extends RuntimeException {

    public CompanyHasEmployeesException(Long companyId, long employeeCount) {
        super("公司下仍有 " + employeeCount + " 名员工，不能删除: id=" + companyId);
    }
}