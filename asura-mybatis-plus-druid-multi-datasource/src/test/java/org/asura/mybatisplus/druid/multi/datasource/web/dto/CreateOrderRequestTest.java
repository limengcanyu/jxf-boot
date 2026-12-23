package org.asura.mybatisplus.druid.multi.datasource.web.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import org.asura.mybatisplus.druid.multi.datasource.domain.OrderItem;
import org.asura.mybatisplus.druid.multi.datasource.service.dto.CreateOrderCommand;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;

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

    @Test
    @DisplayName("列宽与精度在请求体这一层就拦住：超长/超精度直接是 400，不会打到 MySQL 变 500")
    void rejectsValuesWiderThanColumns() {
        Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

        // 实测改前这三种都是 500「服务内部错误」：MySQL 报 Data truncation / Out of range
        Set<ConstraintViolation<CreateOrderRequest>> tooLongOrderNo = validator.validate(
                new CreateOrderRequest("X".repeat(65), 1L, 2L, List.of(
                        new OrderItemRequest("键盘", 1, new BigDecimal("1.00")))));
        assertThat(tooLongOrderNo).extracting(v -> v.getMessage())
                .anyMatch(message -> message.contains("64"));

        Set<ConstraintViolation<CreateOrderRequest>> tooLongName = validator.validate(
                new CreateOrderRequest("SO-1", 1L, 2L, List.of(
                        new OrderItemRequest("名".repeat(129), 1, new BigDecimal("1.00")))));
        assertThat(tooLongName).extracting(v -> v.getMessage())
                .anyMatch(message -> message.contains("128"));

        Set<ConstraintViolation<CreateOrderRequest>> tooPrecisePrice = validator.validate(
                new CreateOrderRequest("SO-1", 1L, 2L, List.of(
                        new OrderItemRequest("键盘", 1, new BigDecimal("99999999999.99")))));
        assertThat(tooPrecisePrice).extracting(v -> v.getMessage())
                .anyMatch(message -> message.contains("DECIMAL(12,2)"));
    }

}