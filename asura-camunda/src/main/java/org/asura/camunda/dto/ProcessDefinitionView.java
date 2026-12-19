package org.asura.camunda.dto;

public record ProcessDefinitionView(
        String id,
        String key,
        String name,
        int version,
        boolean suspended,
        String deploymentId,
        String resourceName) {
}
