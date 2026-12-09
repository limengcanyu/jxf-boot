package org.asura.database.support.exception;

import org.springframework.http.HttpStatus;

/**
 * 可映射为 HTTP 状态码的业务异常基类。
 */
public abstract class ApiException extends RuntimeException {

    private final HttpStatus status;

    protected ApiException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
