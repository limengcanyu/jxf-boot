package org.asura.camunda.dto;

import java.time.Instant;

public record ActivityView(
        String activityId,
        String activityName,
        String activityType,
        String assignee,
        Instant startTime,
        Instant endTime,
        Long durationInMillis,
        boolean canceled) {
}
