package org.asura.mybatisplus.druid.dynamic.datasource.support.exception;

import org.springframework.http.HttpStatus;

/**
 * 带 HTTP 状态的业务异常基类，由 {@code ApiExceptionHandler} 统一转 problem+json。
 */
public abstract class ApiException extends RuntimeException {

    private final HttpStatus status;

    protected ApiException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }
}
