package org.asura.flowable.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.Map;

/**
 * 完成任务请求。
 *
 * @param action    approve 通过 / reject 驳回，会转成流程变量 approved
 * @param comment   审批意见，写进 Flowable 的 task comment
 * @param variables 需要额外写入的流程变量
 */
public record CompleteTaskRequest(
        @NotBlank(message = "action 不能为空，取值 approve 或 reject")
        String action,

        @Size(max = 500, message = "comment 长度不能超过 500")
        String comment,

        Map<String, Object> variables) {
}
