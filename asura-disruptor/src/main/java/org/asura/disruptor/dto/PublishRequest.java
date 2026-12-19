package org.asura.disruptor.dto;

/**
 * 发布请求。
 *
 * <p>没有用 {@code @NotBlank}：模块没引 {@code spring-boot-starter-validation}（{@code asura-webmvc-deps}
 * 只带 {@code starter-web}），标了注解也不会生效，反而让人以为校验过了。这里由 controller 手工判空，
 * 空 {@code type} 直接 400。
 */
public record PublishRequest(String type, String payload) {
}