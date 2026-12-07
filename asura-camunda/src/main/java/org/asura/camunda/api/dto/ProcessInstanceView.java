package org.asura.camunda.api.dto;

import java.time.Instant;

public record ProcessInstanceView(
        String id,
        String definitionId,
        String definitionKey,
        String businessKey,
        boolean suspended,
        boolean ended,
        Instant startTime,
        Instant endTime,
        String deleteReason) {
}
