package org.asura.mybatisplus.druid.dynamic.datasource.tenant.exception;

import org.asura.mybatisplus.druid.dynamic.datasource.support.exception.ApiException;
import org.springframework.http.HttpStatus;

public class TenantLimitExceededException extends ApiException {

    public TenantLimitExceededException(int max) {
        super(HttpStatus.CONFLICT, "租户数量已达上限：" + max);
    }
}
