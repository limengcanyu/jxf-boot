package org.asura.sse.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 订阅/退订请求。
 */
public record SubscribeRequest(
        @NotBlank(message = "频道不能为空")
        @Size(max = 64, message = "频道名不能超过 64 字符")
        String channel) {
}