package org.asura.security.web.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 注册请求。
 * <p>
 * 密码上限 64 个字符不是随便定的：BCrypt 只使用密码的**前 72 字节**，
 * 超出部分被静默丢弃。UTF-8 下一个汉字 3 字节，64 个汉字就是 192 字节——
 * 用户以为设了长密码，实际只有前 24 个字生效。留出余量的上限比"看起来更宽松"更安全。
 */
public record RegisterRequest(
        @NotBlank(message = "用户名不能为空")
        @Pattern(regexp = "^[a-zA-Z0-9_.-]{3,32}$", message = "用户名只能是 3~32 位字母、数字、下划线、点或短横线")
        String username,

        @NotBlank(message = "密码不能为空")
        @Size(min = 8, max = 64, message = "密码长度需在 8~64 个字符之间")
        String password,

        @Email(message = "邮箱格式不正确")
        @Size(max = 100, message = "邮箱最长 100 个字符")
        String email,

        @Size(max = 64, message = "姓名最长 64 个字符")
        String fullName) {
}