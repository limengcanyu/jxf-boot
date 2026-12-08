package org.asura.liteflow.service.exception;

import org.springframework.http.HttpStatus;

/**
 * 下单链路上的业务异常基类：带 HTTP 状态，由 web 层翻译成 ProblemDetail。
 */
public abstract class OrderFlowException extends RuntimeException {

    private final HttpStatus status;

    protected OrderFlowException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
