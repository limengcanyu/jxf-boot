package org.asura.ddd.structure.user.web.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** 修改资料请求。 */
public record UpdateProfileRequest(
        @NotBlank(message = "邮箱不能为空") @Email(message = "邮箱格式不正确") String email,
        @NotBlank(message = "区号不能为空") @Pattern(regexp = "\\+\\d{1,4}", message = "区号应形如 +86") String countryCode,
        @NotBlank(message = "手机号不能为空") @Pattern(regexp = "\\d{7,15}", message = "手机号应为 7~15 位数字") String phoneNumber,
        @NotNull(message = "地址不能为空") @Valid AddressRequest address) {
}
