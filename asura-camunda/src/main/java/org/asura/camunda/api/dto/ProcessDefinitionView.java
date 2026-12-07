package org.asura.camunda.api.dto;

public record ProcessDefinitionView(
        String id,
        String key,
        String name,
        int version,
        boolean suspended,
        String deploymentId,
        String resourceName) {
}
