package org.asura.flowable.service.exception;

import org.springframework.http.HttpStatus;

/**
 * 流程定义不存在或未部署。
 */
public class ProcessDefinitionNotFoundException extends WorkflowException {

    public ProcessDefinitionNotFoundException(String definitionRef) {
        super("PROCESS_DEFINITION_NOT_FOUND", HttpStatus.NOT_FOUND, "流程定义不存在: " + definitionRef);
    }
}
