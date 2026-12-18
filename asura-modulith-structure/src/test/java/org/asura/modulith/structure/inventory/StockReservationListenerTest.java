package org.asura.modulith.structure.inventory;

import org.asura.modulith.structure.shared.event.OrderPlacedEvent;
import org.asura.modulith.structure.shared.event.StockReservedEvent;
import org.asura.modulith.structure.shared.event.StockShortageEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 下单事件的库存处理：成功回"已锁定"，失败回"没锁上 + 为什么"。
 *
 * <p>失败一律走结果事件而不是抛异常。抛出去事件会被标成 {@code FAILED} 留在注册表里，
 * 而"商品不存在"补录数据也不会自动重投，订单只会永远停在 PENDING。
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
        when(inventoryService.tryReserve(2L, 3)).thenReturn(StockReservation.reserved(3));

        listener.onOrderPlaced(new OrderPlacedEvent(9L, 1L, 2L, 3));

        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(events).publishEvent(captor.capture());
        assertThat(captor.getValue()).isEqualTo(new StockReservedEvent(9L));
    }

    @Test
    @DisplayName("库存不足：发未锁定事件，数量、可用量与原因都要带出去")
    void publishesShortageEvent() {
        when(inventoryService.tryReserve(2L, 3)).thenReturn(StockReservation.shortage(1, "库存不足"));

        listener.onOrderPlaced(new OrderPlacedEvent(9L, 1L, 2L, 3));

        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(events).publishEvent(captor.capture());
        assertThat(captor.getValue()).isEqualTo(new StockShortageEvent(9L, 2L, 3, 1, "库存不足"));
    }

    @Test
    @DisplayName("商品不存在：照样发未锁定事件，订单能收口成 REJECTED，不会挂在 PENDING")
    void missingProductAlsoPublishesShortage() {
        when(inventoryService.tryReserve(404L, 1)).thenReturn(StockReservation.shortage(0, "商品不存在"));

        listener.onOrderPlaced(new OrderPlacedEvent(9L, 1L, 404L, 1));

        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(events).publishEvent(captor.capture());
        assertThat(captor.getValue()).isEqualTo(new StockShortageEvent(9L, 404L, 1, 0, "商品不存在"));
    }
}