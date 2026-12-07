package org.asura.camunda.api.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LeaveSubmitRequest(
        @NotBlank(message = "不能为空") @Size(max = 64) String businessKey,
        @NotBlank(message = "不能为空") @Size(max = 64) String applicant,
        @Min(value = 1, message = "至少1天") int leaveDays,
        @Size(max = 512) String reason) {
}
