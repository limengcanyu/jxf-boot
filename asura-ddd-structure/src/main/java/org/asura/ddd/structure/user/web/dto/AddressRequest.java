package org.asura.ddd.structure.user.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/** 地址请求体，嵌套在注册/改资料请求里。 */
public record AddressRequest(
        @NotBlank(message = "省份不能为空") String province,
        @NotBlank(message = "城市不能为空") String city,
        @NotBlank(message = "区县不能为空") String district,
        @NotBlank(message = "详细地址不能为空") String detail,
        @NotBlank(message = "邮编不能为空") @Pattern(regexp = "\\d{6}", message = "邮编应为 6 位数字") String zipCode) {
}
