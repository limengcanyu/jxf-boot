package org.asura.security.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 登录请求。
 * <p>
 * 不用 Map 收请求体：Map 拿不到字段校验，也把"缺字段"变成看不懂的空指针。
 * <p>
 * 密码加 72 字符上限是为了少算一次 BCrypt：注册侧最长的合法密码是 64 字符，
 * 登录时超过 72 字符的输入必然 {@code matches} 返回 false，没必要每次都跑一遍
 * 约 100ms 的哈希。超长密码回 400 而不是 401，不泄漏任何"用户名是否存在"的信息。
 */
public record LoginRequest(
        @NotBlank(message = "用户名不能为空") String username,

        @NotBlank(message = "密码不能为空")
        @Size(max = 72, message = "密码最长 72 个字符")
        String password) {
}
