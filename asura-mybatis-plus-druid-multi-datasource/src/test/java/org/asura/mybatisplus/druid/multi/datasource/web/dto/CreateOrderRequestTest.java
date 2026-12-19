package org.asura.mybatisplus.druid.multi.datasource.web.dto;

import java.math.BigDecimal;
import java.util.List;

import org.asura.mybatisplus.druid.multi.datasource.domain.OrderItem;
import org.asura.mybatisplus.druid.multi.datasource.service.dto.CreateOrderCommand;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CreateOrderRequestTest {

    @Test
    @DisplayName("请求体转命令时逐项映射，价格精度原样保留")
    void toCommandMapsItems() {
        CreateOrderRequest request = new CreateOrderRequest("SO-1", 1L, 2L, List.of(
                new OrderItemRequest("机械键盘", 1, new BigDecimal("199.00")),
                new OrderItemRequest("鼠标垫", 2, new BigDecimal("30.5"))));

        CreateOrderCommand command = request.toCommand();

        assertThat(command.orderNo()).isEqualTo("SO-1");
        assertThat(command.userId()).isEqualTo(1L);
        assertThat(command.companyId()).isEqualTo(2L);
        assertThat(command.items()).extracting(OrderItem::productName)
                .containsExactly("机械键盘", "鼠标垫");
        assertThat(command.items().get(1).price()).isEqualByComparingTo("30.50");
    }

    @Test
    @DisplayName("金额不来自请求：命令里根本没有金额字段")
    void commandHasNoAmount() {
        CreateOrderRequest request = new CreateOrderRequest("SO-1", 1L, 2L, List.of(
                new OrderItemRequest("键盘", 1, new BigDecimal("1.00"))));

        assertThat(request.toCommand().getClass().getRecordComponents())
                .extracting(component -> component.getName())
                .doesNotContain("amount");
    }

}