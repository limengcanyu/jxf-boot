package org.asura.shardingsphere.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

import org.asura.shardingsphere.service.dto.CreateCustomerCommand;

/**
 * 注册客户请求体。
 */
public record CreateCustomerRequest(

        @NotBlank(message = "name 不能为空")
        String name,

        @NotBlank(message = "mobile 不能为空")
        @Pattern(regexp = "\\d{11}", message = "mobile 必须是 11 位数字")
        String mobile) {

    public CreateCustomerCommand toCommand() {
        return new CreateCustomerCommand(name, mobile);
    }
}
