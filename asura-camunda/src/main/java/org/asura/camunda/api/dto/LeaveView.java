package org.asura.camunda.api.dto;

import java.time.Instant;

public record LeaveView(
        Long id,
        String businessKey,
        String applicant,
        int leaveDays,
        String reason,
        String status,
        String processInstanceId,
        Instant createdAt,
        Instant updatedAt) {
}
