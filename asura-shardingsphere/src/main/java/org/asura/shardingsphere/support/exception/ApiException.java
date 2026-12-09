package org.asura.shardingsphere.support.exception;

import org.springframework.http.HttpStatus;

/**
 * 业务异常基类，由 {@code ApiExceptionHandler} 统一转成 problem+json。
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;

    public ApiException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
