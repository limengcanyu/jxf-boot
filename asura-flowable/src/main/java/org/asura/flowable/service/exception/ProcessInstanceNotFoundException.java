package org.asura.flowable.service.exception;

import org.springframework.http.HttpStatus;

/**
 * 流程实例不存在（运行中的和历史表里都没有）。
 */
public class ProcessInstanceNotFoundException extends WorkflowException {

    public ProcessInstanceNotFoundException(String processInstanceId) {
        super("PROCESS_INSTANCE_NOT_FOUND", HttpStatus.NOT_FOUND,
                "流程实例不存在: " + processInstanceId);
    }
}
