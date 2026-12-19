package org.asura.flowable.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 部署流程定义请求。
 *
 * @param name    部署名称，同时作为资源文件名前缀
 * @param bpmnXml BPMN 2.0 XML 内容
 */
public record DeployProcessRequest(
        @NotBlank(message = "name 不能为空")
        @Size(max = 100, message = "name 长度不能超过 100")
        String name,

        @NotBlank(message = "bpmnXml 不能为空")
        String bpmnXml) {
}
