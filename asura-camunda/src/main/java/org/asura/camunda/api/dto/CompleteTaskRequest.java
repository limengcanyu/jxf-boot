package org.asura.camunda.api.dto;

import jakarta.validation.constraints.Size;

import java.util.Map;

public record CompleteTaskRequest(
        Map<String, Object> variables,
        @Size(max = 500, message = "审批意见不能超过500字") String comment) {
}
