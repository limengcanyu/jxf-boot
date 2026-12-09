package org.asura.mybatisplus.druid.dynamic.datasource.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record RegisterTenantRequest(
        @NotBlank(message = "租户 key 不能为空")
        @Pattern(regexp = "^[a-z][a-z0-9_]{2,31}$", message = "租户 key 只能是小写字母开头、3~32 位的字母/数字/下划线")
        String key,

        @NotBlank(message = "租户名称不能为空")
        String displayName) {
}
