package org.asura.mybatisplus.druid.dynamic.datasource.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateUserRequest(
        @NotBlank(message = "用户名不能为空")
        @Size(min = 3, max = 32, message = "用户名需为 3~32 位")
        String username,

        @NotBlank(message = "显示名不能为空")
        @Size(max = 64, message = "显示名最长 64 位")
        String displayName) {
}
