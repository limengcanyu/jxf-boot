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
import static org.mockito.Mockito.doThrow;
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
        when(userService.decrementOrderCount(1L)).thenReturn(true);

        assertThatThrownBy(() -> service.place(COMMAND))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("订单号已存在");

        verify(userService).decrementOrderCount(1L);
    }

    @Test
    @DisplayName("补偿没命中任何行时仍抛原异常，只是账已经不平，需要留痕")
    void compensationThatMissesEveryRowDoesNotMaskOriginalError() {
        when(userService.require(1L)).thenReturn(USER);
        when(companyService.require(2L)).thenReturn(COMPANY);
        ConflictException original = new ConflictException("订单号已存在：SO-1");
        when(orderService.create(COMMAND)).thenThrow(original);
        // 用户行在“加计数”和“补偿”之间被删了：补偿返回 false，但这不是异常
        when(userService.decrementOrderCount(1L)).thenReturn(false);

        assertThatThrownBy(() -> service.place(COMMAND)).isSameAs(original);
        // 没命中行不算补偿失败，所以不该被当成 suppressed 挂上去
        assertThat(original.getSuppressed()).isEmpty();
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

    @Test
    @DisplayName("补偿自己也失败时，抛给上层的仍是订单写入的那个异常")
    void compensationFailureDoesNotMaskOriginalError() {
        when(userService.require(1L)).thenReturn(USER);
        when(companyService.require(2L)).thenReturn(COMPANY);
        OrderWriteFailed original = new OrderWriteFailed("订单库不可用");
        when(orderService.create(COMMAND)).thenThrow(original);
        // decrementOrderCount 是 void，只能用 doThrow 打桩
        doThrow(new IllegalStateException("用户库也挂了")).when(userService).decrementOrderCount(1L);

        // 如果补偿异常直接往上冒，调用方看到的是“用户库挂了”，与订单没建成这个事实无关
        assertThatThrownBy(() -> service.place(COMMAND)).isSameAs(original);

        assertThat(original.getSuppressed()).hasSize(1);
        assertThat(original.getSuppressed()[0])
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("用户库也挂了");
    }

    /** 用一个具体子类代表“订单库写失败”，非业务的 RuntimeException 也行。 */
    private static final class OrderWriteFailed extends RuntimeException {

        OrderWriteFailed(String message) {
            super(message);
        }
    }

}