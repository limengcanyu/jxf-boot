package org.asura.mybatisplus.druid.multi.datasource.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import org.asura.mybatisplus.druid.multi.datasource.domain.Company;
import org.asura.mybatisplus.druid.multi.datasource.domain.Order;
import org.asura.mybatisplus.druid.multi.datasource.domain.OrderItem;
import org.asura.mybatisplus.druid.multi.datasource.domain.OrderStatus;
import org.asura.mybatisplus.druid.multi.datasource.domain.User;
import org.asura.mybatisplus.druid.multi.datasource.exception.ConflictException;
import org.asura.mybatisplus.druid.multi.datasource.service.dto.CreateOrderCommand;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 跨库下单编排：两个本地事务的顺序，以及订单写失败后的补偿。
 */
class OrderPlacementServiceTest {

    private static final List<OrderItem> ITEMS =
            List.of(new OrderItem("机械键盘", 1, new BigDecimal("199.00")));

    private static final CreateOrderCommand COMMAND = new CreateOrderCommand("SO-1", 1L, 2L, ITEMS);

    private static final User USER = new User(1L, "alice", "爱丽丝", 0, Instant.EPOCH);

    private static final Company COMPANY = new Company(2L, "C001", "成都光影科技有限公司");

    private final UserService userService = mock(UserService.class);

    private final CompanyService companyService = mock(CompanyService.class);

    private final OrderService orderService = mock(OrderService.class);

    private final OrderPlacementService service =
            new OrderPlacementService(userService, companyService, orderService);

    @Test
    @DisplayName("先校验两个库、再给用户计数、最后写订单")
    void happyPathOrderIsSequential() {
        when(userService.require(1L)).thenReturn(USER);
        when(companyService.require(2L)).thenReturn(COMPANY);
        Order created = new Order(9L, "SO-1", 1L, 2L, new BigDecimal("199.00"),
                OrderStatus.CREATED, ITEMS, Instant.EPOCH, 0);
        when(orderService.create(COMMAND)).thenReturn(created);

        assertThat(service.place(COMMAND)).isSameAs(created);

        var ordered = inOrder(userService, companyService, orderService);
        ordered.verify(userService).require(1L);
        ordered.verify(companyService).require(2L);
        ordered.verify(userService).incrementOrderCount(1L);
        ordered.verify(orderService).create(COMMAND);
        verify(userService, never()).decrementOrderCount(any());
    }

    @Test
    @DisplayName("订单库写失败要补偿用户计数，并把原异常继续抛给上层")
    void compensatesWhenOrderFails() {
        when(userService.require(1L)).thenReturn(USER);
        when(companyService.require(2L)).thenReturn(COMPANY);
        when(orderService.create(COMMAND)).thenThrow(new ConflictException("订单号已存在：SO-1"));

        assertThatThrownBy(() -> service.place(COMMAND))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("订单号已存在");

        verify(userService).decrementOrderCount(1L);
    }

    @Test
    @DisplayName("校验阶段就失败时不能先加计数，也不需要补偿")
    void validationFailureDoesNotTouchCounts() {
        when(userService.require(1L)).thenThrow(new ConflictException("用户不存在"));

        assertThatThrownBy(() -> service.place(COMMAND)).isInstanceOf(ConflictException.class);

        verify(userService, never()).incrementOrderCount(any());
        verify(userService, never()).decrementOrderCount(any());
        verify(orderService, never()).create(any());
    }

}