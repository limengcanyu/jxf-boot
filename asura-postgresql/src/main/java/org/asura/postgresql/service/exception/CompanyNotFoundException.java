package org.asura.postgresql.service.exception;

/**
 * 公司不存在。REST 层映射为 404。
 */
public class CompanyNotFoundException extends RuntimeException {

    public CompanyNotFoundException(Long id) {
        super("公司不存在: id=" + id);
    }
}