package org.asura.hutool.dto;

/**
 * 格式校验结果。
 *
 * <p>不回显被校验的 value：这里校验的往往是手机号、身份证这类敏感值，
 * 回显它就等于把结果里最该保护的部分又发了一遍。
 */
public record ValidateResponse(String type, boolean valid) {
}
