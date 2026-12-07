package org.asura.camunda.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.Map;

public record StartProcessRequest(
        @NotBlank(message = "不能为空") String processDefinitionKey,
        @Size(max = 64, message = "长度不能超过64") String businessKey,
        Map<String, Object> variables) {
}
