package org.asura.flowable.service.exception;

import org.springframework.http.HttpStatus;

/**
 * 请求本身不合法：动作码不认识、分页参数越界、待部署的 BPMN 解析失败等。
 */
public class InvalidRequestException extends WorkflowException {

    public InvalidRequestException(String message) {
        super("INVALID_REQUEST", HttpStatus.BAD_REQUEST, message);
    }

    public InvalidRequestException(String message, Throwable cause) {
        super("INVALID_REQUEST", HttpStatus.BAD_REQUEST, message, cause);
    }
}
