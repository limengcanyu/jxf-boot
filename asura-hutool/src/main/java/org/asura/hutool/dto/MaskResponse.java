package org.asura.hutool.dto;

/**
 * 脱敏结果。
 *
 * <p>只回脱敏后的值，不回原值——接口返回原值等于让脱敏白做。
 */
public record MaskResponse(String masked) {
}
