package org.asura.mybatisplus.druid.dynamic.datasource.tenant.exception;

import org.asura.mybatisplus.druid.dynamic.datasource.support.exception.ApiException;
import org.springframework.http.HttpStatus;

public class UnknownTenantException extends ApiException {

    public UnknownTenantException(String key) {
        super(HttpStatus.NOT_FOUND, "租户不存在：" + key);
    }
}
