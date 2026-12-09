package org.asura.mybatisplus.druid.dynamic.datasource.tenant.exception;

import org.asura.mybatisplus.druid.dynamic.datasource.support.exception.ApiException;
import org.springframework.http.HttpStatus;

public class DuplicateTenantException extends ApiException {

    public DuplicateTenantException(String key) {
        super(HttpStatus.CONFLICT, "租户已存在：" + key);
    }
}
