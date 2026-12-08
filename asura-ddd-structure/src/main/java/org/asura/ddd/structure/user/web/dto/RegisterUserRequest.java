package org.asura.ddd.structure.user.web.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * 注册请求。
 * <p>
 * 全部用包装类型 + 注解：Boot 4 的 Jackson 默认 {@code FAIL_ON_NULL_FOR_PRIMITIVES}，
 * 缺字段时如果字段是 {@code int}，报的错会离真实原因很远。
 */
public record RegisterUserRequest(
        @NotBlank(message = "用户名不能为空")
        @Pattern(regexp = "[a-zA-Z0-9_]{3,32}", message = "用户名需为 3~32 位字母、数字或下划线") String username,
        @NotBlank(message = "邮箱不能为空") @Email(message = "邮箱格式不正确") String email,
        @NotBlank(message = "区号不能为空") @Pattern(regexp = "\\+\\d{1,4}", message = "区号应形如 +86") String countryCode,
        @NotBlank(message = "手机号不能为空") @Pattern(regexp = "\\d{7,15}", message = "手机号应为 7~15 位数字") String phoneNumber,
        @NotNull(message = "地址不能为空") @Valid AddressRequest address) {
}
