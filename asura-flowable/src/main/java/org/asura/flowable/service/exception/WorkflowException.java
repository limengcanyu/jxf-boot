package org.asura.flowable.service.exception;

import org.springframework.http.HttpStatus;

/**
 * 流程相关业务异常。
 *
 * <p>带上稳定的错误码和 HTTP 状态，web 层的异常处理器直接照搬，不再按异常类型一个个 if。
 * 错误码是给调用方判断用的，别在中英文案上做分支。
 */
public class WorkflowException extends RuntimeException {

    private final String code;
    private final HttpStatus status;

    public WorkflowException(String code, HttpStatus status, String message) {
        super(message);
        this.code = code;
        this.status = status;
    }

    public WorkflowException(String code, HttpStatus status, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
        this.status = status;
    }

    public String getCode() {
        return code;
    }

    public HttpStatus getStatus() {
        return status;
    }
}