package org.asura.mybatisplus.druid.multi.datasource.support.exception;

import org.springframework.http.HttpStatus;

/**
 * 能被 Controller 翻译成 HTTP 响应的业务异常。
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
