package org.asura.custom.starter.test.web.dto;

/**
 * 当前生效的 acme 配置。
 *
 * <p>只暴露 apiKey 是否配置，不回显 apiKey 本身——配置摘要出现在响应里是常见的泄密途径。
 */
public record AcmeInfoResponse(
        boolean enabled,
        String baseUrl,
        boolean checkLocation,
        String loginTimeout,
        boolean apiKeyConfigured) {
}
