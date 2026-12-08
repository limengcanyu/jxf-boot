package org.asura.flowable.service.exception;

import org.springframework.http.HttpStatus;

/**
 * 待办任务不存在（可能已办结或被撤销）。
 */
public class TaskNotFoundException extends WorkflowException {

    public TaskNotFoundException(String taskId) {
        super("TASK_NOT_FOUND", HttpStatus.NOT_FOUND, "任务不存在或已办结: " + taskId);
    }
}
