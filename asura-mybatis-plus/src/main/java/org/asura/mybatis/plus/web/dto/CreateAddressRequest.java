package org.asura.mybatis.plus.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record CreateAddressRequest(
        @NotBlank(message = "收货人不能为空") String receiver,
        @NotBlank(message = "手机号不能为空")
        @Pattern(regexp = "\\d{7,15}", message = "手机号应为 7~15 位数字") String phone,
        @NotBlank(message = "详细地址不能为空") String detail) {
}
