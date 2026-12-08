package org.asura.security.web.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 启停账号。
 * <p>
 * {@code Boolean} 而不是 {@code boolean}：Boot 4 的 Jackson 默认
 * {@code FAIL_ON_NULL_FOR_PRIMITIVES=true}，请求体缺这个字段时，用原始类型会报
 * "Cannot map null into type boolean"，报错位置和真实原因差得很远。
 */
public record SetEnabledRequest(@NotNull(message = "enabled 不能为空") Boolean enabled) {
}