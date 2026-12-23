package org.asura.mybatisplus.druid.multi.datasource.web.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import org.asura.mybatisplus.druid.multi.datasource.domain.OrderItem;
import org.asura.mybatisplus.druid.multi.datasource.service.dto.CreateOrderCommand;

public record CreateOrderRequest(

        @NotBlank(message = "orderNo 不能为空")
        @Size(max = 64, message = "orderNo 不能超过 64 个字符")
        String orderNo,

        @NotNull(message = "userId 不能为空")
        Long userId,

        @NotNull(message = "companyId 不能为空")
        Long companyId,

        @NotEmpty(message = "items 不能为空")
        @Valid
        List<OrderItemRequest> items) {

    public CreateOrderCommand toCommand() {
        return new CreateOrderCommand(orderNo, userId, companyId,
                items.stream()
                        .map(item -> new OrderItem(item.productName(), item.quantity(), item.price()))
                        .toList());
    }
}
