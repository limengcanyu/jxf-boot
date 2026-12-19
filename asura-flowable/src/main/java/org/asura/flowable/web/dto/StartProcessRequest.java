package org.asura.flowable.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.Map;

/**
 * 发起流程请求。
 *
 * @param processDefinitionKey 流程定义 key，对应 BPMN 里 &lt;process id&gt;
 * @param businessKey          业务主键，用于把流程实例和业务单据关联起来，建议全局唯一
 * @param initiator            发起人，写进流程变量 initiator
 * @param variables            业务变量，会作为流程变量传入
 */
public record StartProcessRequest(
        @NotBlank(message = "processDefinitionKey 不能为空")
        String processDefinitionKey,

        @Size(max = 64, message = "businessKey 长度不能超过 64")
        String businessKey,

        @Size(max = 64, message = "initiator 长度不能超过 64")
        String initiator,

        Map<String, Object> variables) {
}
