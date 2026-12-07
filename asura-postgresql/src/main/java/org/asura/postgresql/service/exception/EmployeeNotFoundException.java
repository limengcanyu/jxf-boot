package org.asura.postgresql.service.exception;

/**
 * 员工不存在。REST 层映射为 404。
 */
public class EmployeeNotFoundException extends RuntimeException {

    public EmployeeNotFoundException(Long id) {
        super("员工不存在: id=" + id);
    }
}