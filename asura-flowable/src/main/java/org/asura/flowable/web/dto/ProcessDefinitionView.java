package org.asura.flowable.web.dto;

import java.time.Instant;

/**
 * 流程定义视图。
 */
public record ProcessDefinitionView(
        String processDefinitionId,
        String processDefinitionKey,
        String name,
        int version,
        String description,
        String deploymentId,
        String resourceName,
        boolean suspended,
        Instant deploymentTime) {
}
