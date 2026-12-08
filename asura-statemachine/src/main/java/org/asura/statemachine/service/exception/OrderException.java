package org.asura.statemachine.service.exception;

import org.springframework.http.HttpStatus;

/**
 * 业务异常基类：携带 HTTP 状态，由 web 层统一翻译成 ProblemDetail。
 * 内置的 IllegalArgumentException/IllegalStateException 不要直接往上抛——它们既说不清语义，
 * 又会被通用的异常映射误判成 400/409。
 */
public abstract class OrderException extends RuntimeException {

    private final HttpStatus status;

    protected OrderException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}