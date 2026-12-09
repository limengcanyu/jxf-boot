package org.asura.mybatisplus.druid.dynamic.datasource.tenant.exception;

import org.asura.mybatisplus.druid.dynamic.datasource.support.exception.ApiException;
import org.springframework.http.HttpStatus;

public class InvalidTenantException extends ApiException {

    public InvalidTenantException(String message) {
        super(HttpStatus.BAD_REQUEST, message);
    }
}
