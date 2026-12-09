package org.asura.custom.starter.test.support.exception;

import org.springframework.http.HttpStatus;

/** 带 HTTP 状态码的业务异常基类，由 {@code ApiExceptionHandler} 统一转成 RFC 9457 问题详情。 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;

    public ApiException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }
}
