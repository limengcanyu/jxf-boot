package org.asura.custom.starter.test.web.dto;

/** 签名请求。payload 的校验放在控制器里做，避免为了一个 @NotBlank 引入完整校验栈。 */
public record SignRequest(String payload) {
}
