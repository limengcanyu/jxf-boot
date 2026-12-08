package org.asura.security.web.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 登录请求。
 * <p>
 * 不用 Map 收请求体：Map 拿不到字段校验，也把"缺字段"变成看不懂的空指针。
 */
public record LoginRequest(
        @NotBlank(message = "用户名不能为空") String username,
        @NotBlank(message = "密码不能为空") String password) {
}