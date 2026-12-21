package org.asura.database.web.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.asura.database.service.dto.CreateUserCommand;

/**
 * 新增 / 修改用户请求体。
 */
public record CreateUserRequest(

        @NotBlank(message = "name 不能为空")
        @Size(max = 30, message = "name 最长 30 个字符")
        String name,

        @NotNull(message = "age 不能为空")
        @Min(value = 0, message = "age 不能小于 0")
        @Max(value = 150, message = "age 不能大于 150")
        Integer age,

        @NotBlank(message = "email 不能为空")
        @Email(message = "email 格式不正确")
        @Size(max = 120, message = "email 最长 120 个字符")
        String email) {

    public CreateUserCommand toCommand() {
        return new CreateUserCommand(name, age, email);
    }
}
