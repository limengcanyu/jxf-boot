package org.asura.async.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 审计请求。
 * <p>
 * {@code reason} 是必填业务字段（谁、为什么动了这单），用 {@code @NotBlank} 卡在入口，
 * 后台异步任务就不用再判断一次空值。
 */
public record AuditRequest(
        @NotBlank(message = "审计原因不能为空")
        @Size(max = 128, message = "审计原因不能超过 128 字符")
        String reason,
        String operator) {
}