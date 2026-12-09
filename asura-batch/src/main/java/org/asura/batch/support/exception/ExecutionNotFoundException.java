package org.asura.batch.support.exception;

import org.springframework.http.HttpStatus;

/**
 * 执行记录不存在（JobExplorer 返回 null）。
 */
public class ExecutionNotFoundException extends ApiException {

    public ExecutionNotFoundException(long executionId) {
        super(HttpStatus.NOT_FOUND, "执行记录不存在：" + executionId);
    }
}
