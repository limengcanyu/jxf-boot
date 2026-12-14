package org.asura.modulith.structure.inventory;

import org.asura.modulith.structure.shared.event.OrderPlacedEvent;
import org.asura.modulith.structure.shared.event.StockReservedEvent;
import org.asura.modulith.structure.shared.event.StockShortageEvent;
import org.asura.modulith.structure.shared.exception.ProductNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 下单事件的库存处理：成功回"已锁定"，不足回"缺多少"，商品不存在则把异常抛回去。
 *
 * <p>最后一条是这套机制的关键：抛出去事件才会停在注册表里等重投；
 * 如果把异常吞掉改成"库存不足"，商品补上以后订单永远不会被确认。
 */
class StockReservationListenerTest {

    private InventoryService inventoryService;
    private ApplicationEventPublisher events;
    private StockReservationListener listener;

    @BeforeEach
    void setUp() {
        inventoryService = mock(InventoryService.class);
        events = mock(ApplicationEventPublisher.class);
        listener = new StockReservationListener(inventoryService, events);
    }

    @Test
    @DisplayName("扣减成功：只发已锁定事件，不带多余字段")
    void publishesReservedEvent() {
        when(inventoryService.tryReserve(2L, 3)).thenReturn(new StockReservation(true, 3));

        listener.onOrderPlaced(new OrderPlacedEvent(9L, 1L, 2L, 3));

        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(events).publishEvent(captor.capture());
        assertThat(captor.getValue()).isEqualTo(new StockReservedEvent(9L));
    }

    @Test
    @DisplayName("库存不足：发缺货事件，数量与可用量都要带出去")
    void publishesShortageEvent() {
        when(inventoryService.tryReserve(2L, 3)).thenReturn(new StockReservation(false, 1));

        listener.onOrderPlaced(new OrderPlacedEvent(9L, 1L, 2L, 3));

        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(events).publishEvent(captor.capture());
        assertThat(captor.getValue()).isEqualTo(new StockShortageEvent(9L, 2L, 3, 1));
    }

    @Test
    @DisplayName("商品不存在：异常必须抛出去，事件留在注册表等重投，不能发任何结果事件")
    void rethrowsProductNotFoundSoEventCanBeRetried() {
        when(inventoryService.tryReserve(404L, 1)).thenThrow(new ProductNotFoundException(404L));

        assertThatThrownBy(() -> listener.onOrderPlaced(new OrderPlacedEvent(9L, 1L, 404L, 1)))
                .isInstanceOf(ProductNotFoundException.class)
                .hasMessageContaining("404");
        verify(events, never()).publishEvent(any());
    }
}