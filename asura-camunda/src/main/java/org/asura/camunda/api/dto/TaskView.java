package org.asura.camunda.api.dto;

import java.time.Instant;
import java.util.List;

public record TaskView(
        String id,
        String taskDefinitionKey,
        String name,
        String assignee,
        String owner,
        List<String> candidateGroups,
        Instant createTime,
        Instant dueDate,
        int priority,
        String processInstanceId,
        String processDefinitionKey,
        String businessKey) {
}
