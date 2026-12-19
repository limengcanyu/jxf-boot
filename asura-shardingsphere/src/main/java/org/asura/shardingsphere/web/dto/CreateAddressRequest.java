package org.asura.shardingsphere.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import org.asura.shardingsphere.service.dto.CreateAddressCommand;

/**
 * 新增地址请求体。
 */
public record CreateAddressRequest(

        @NotNull(message = "userId 不能为空")
        @Positive(message = "userId 必须为正数")
        Long userId,

        @NotBlank(message = "detail 不能为空")
        String detail) {

    public CreateAddressCommand toCommand() {
        return new CreateAddressCommand(userId, detail);
    }
}
