package org.asura.camunda.dto;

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
