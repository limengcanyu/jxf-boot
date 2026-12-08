package org.asura.modulith.structure.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 注册用户。
 */
public record RegisterUserRequest(
        @NotBlank(message = "用户名不能为空")
        @Pattern(regexp = "^[a-zA-Z0-9_.-]{3,32}$", message = "用户名只能是 3~32 位字母、数字、下划线、点或短横线")
        String username,

        @Size(max = 64, message = "显示名最长 64 个字符")
        String displayName) {
}
