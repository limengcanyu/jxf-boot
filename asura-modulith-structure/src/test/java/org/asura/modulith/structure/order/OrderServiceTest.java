package org.asura.modulith.structure.order;

import org.asura.modulith.structure.order.dto.OrderView;
import org.asura.modulith.structure.order.dto.PlaceOrderRequest;
import org.asura.modulith.structure.shared.event.OrderPlacedEvent;
import org.asura.modulith.structure.shared.exception.OrderNotFoundException;
import org.asura.modulith.structure.shared.exception.UserNotFoundException;
import org.asura.modulith.structure.user.api.UserApi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 下单用例：同步校验用户 → 落订单 → 在事务内发事件。
 *
 * <p>三件事必须成立：用户不存在时一行都不写；订单先以 PENDING 落库；事件的订单号就是刚插入的订单号
 * （错一位下游就扣错单）。
 */
class OrderServiceTest {

    private OrderRepository repository;
    private UserApi userApi;
    private ApplicationEventPublisher events;
    private OrderService service;

    @BeforeEach
    void setUp() {
        repository = mock(OrderRepository.class);
        userApi = mock(UserApi.class);
        events = mock(ApplicationEventPublisher.class);
        service = new OrderService(repository, userApi, events);
    }

    @Test
    @DisplayName("用户存在：订单以 PENDING 落库，事件带刚插入的订单号")
    void placeInsertsPendingOrderAndPublishesEvent() {
        when(repository.insert(1L, 1L, 2, OrderStatus.PENDING)).thenReturn(42L);
        when(repository.findById(42L)).thenReturn(Optional.of(
                new OrderRecord(42L, 1L, 1L, 2, OrderStatus.PENDING, null)));

        OrderView view = service.place(new PlaceOrderRequest(1L, 1L, 2));

        assertThat(view.orderId()).isEqualTo(42L);
        assertThat(view.status()).isEqualTo(OrderStatus.PENDING);
        verify(userApi).requireExists(1L);

        ArgumentCaptor<OrderPlacedEvent> captor = ArgumentCaptor.forClass(OrderPlacedEvent.class);
        verify(events).publishEvent(captor.capture());
        assertThat(captor.getValue())
                .isEqualTo(new OrderPlacedEvent(42L, 1L, 1L, 2));
    }

    @Test
    @DisplayName("用户不存在：立刻 404，不插订单也不发事件")
    void placeStopsWhenUserIsMissing() {
        doThrow(new UserNotFoundException(9L)).when(userApi).requireExists(9L);

        assertThatThrownBy(() -> service.place(new PlaceOrderRequest(9L, 1L, 1)))
                .isInstanceOf(UserNotFoundException.class)
                .hasMessageContaining("用户不存在：9");
        verify(repository, never()).insert(any(Long.class), any(Long.class), any(Integer.class), any());
        verify(events, never()).publishEvent(any());
    }

    @Test
    @DisplayName("订单查不到：404，而且错误里带订单号")
    void requireThrows404() {
        when(repository.findById(7L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.require(7L))
                .isInstanceOf(OrderNotFoundException.class)
                .hasMessageContaining("7");
    }
}