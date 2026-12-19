package org.asura.batch.web.dto;

import jakarta.validation.constraints.Pattern;

/**
 * 触发 job 的请求体，可省略（省略时由服务端生成 runId）。
 */
public record LaunchJobRequest(

        @Pattern(regexp = "[A-Za-z0-9_-]{1,64}",
                message = "runId 只能是字母、数字、下划线、短横线，长度 1~64")
        String runId) {
}
