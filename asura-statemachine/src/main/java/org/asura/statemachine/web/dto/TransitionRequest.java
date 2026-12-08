package org.asura.statemachine.web.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 触发状态流转。事件放在请求体里，而不是 query 参数——它是一次写操作的核心指令，需要被校验、被记录。
 */
public record TransitionRequest(
        @NotBlank(message = "event 不能为空")
        String event) {
}