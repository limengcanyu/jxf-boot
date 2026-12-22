package org.asura.mybatis.plus.web.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 新建用户请求。字段用包装类型，缺字段时能给出"不能为空"而不是反序列化错误。 */
public record CreateUserRequest(
        @NotBlank(message = "用户名不能为空")
        @Pattern(regexp = "[a-zA-Z0-9_]{3,32}", message = "用户名需为 3~32 位字母、数字或下划线") String username,
        @NotNull(message = "年龄不能为空") @Min(value = 1, message = "年龄最小 1") @Max(value = 150, message = "年龄最大 150") Integer age,
        @NotBlank(message = "邮箱不能为空")
        @Email(message = "邮箱格式不正确")
        @Size(max = 128, message = "邮箱最长 128 个字符")
        String email) {
}
