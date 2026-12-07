package org.asura.camunda.api.dto;

import java.time.Instant;

public record HistoricTaskView(
        String id,
        String taskDefinitionKey,
        String name,
        String assignee,
        Instant startTime,
        Instant endTime,
        Long durationInMillis,
        String deleteReason) {
}
