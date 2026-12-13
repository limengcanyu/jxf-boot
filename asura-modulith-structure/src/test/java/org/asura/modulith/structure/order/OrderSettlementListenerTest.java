package org.asura.modulith.structure.order;

import org.asura.modulith.structure.shared.event.StockReservedEvent;
import org.asura.modulith.structure.shared.event.StockShortageEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 结算监听器：把库存模块的结果事件写回订单状态。
 *
 * <p>两个必须成立的行为：状态迁移只从 PENDING 出发（重复投递不能把已确认的订单改掉）；
 * 库存不足的拒绝原因要写清楚"要多少、可用多少"，这是客服看的第一句话。
 */
class OrderSettlementListenerTest {

    private final OrderRepository repository = mock(OrderRepository.class);
    private final OrderSettlementListener listener = new OrderSettlementListener(repository);

    @Test
    @DisplayName("库存确认：订单从 PENDING 变 CONFIRMED，不写拒绝原因")
    void settlesToConfirmed() {
        when(repository.settle(1L, OrderStatus.CONFIRMED, null)).thenReturn(1);

        listener.onStockReserved(new StockReservedEvent(1L));

        verify(repository).settle(eq(1L), eq(OrderStatus.CONFIRMED), isNull());
    }

    @Test
    @DisplayName("重复投递时订单已不是 PENDING，update 影响 0 行，静默忽略而不是抛错")
    void ignoresAlreadySettled() {
        when(repository.settle(anyLong(), any(), any())).thenReturn(0);

        assertThatCode(() -> listener.onStockReserved(new StockReservedEvent(1L)))
                .doesNotThrowAnyException();
        assertThatCode(() -> listener.onStockShortage(new StockShortageEvent(1L, 2L, 9, 2)))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("库存不足：订单变 REJECTED，原因里带需要数量与可用数量")
    void settlesToRejectedWithReason() {
        when(repository.settle(1L, OrderStatus.REJECTED,
                "库存不足：商品 2 需要 9，可用 2")).thenReturn(1);

        listener.onStockShortage(new StockShortageEvent(1L, 2L, 9, 2));

        verify(repository).settle(1L, OrderStatus.REJECTED,
                "库存不足：商品 2 需要 9，可用 2");
    }

    @Test
    @DisplayName("确认事件不会顺手去拒绝，反之亦然")
    void eventsDoNotCrossTalk() {
        when(repository.settle(anyLong(), any(), any())).thenReturn(1);

        listener.onStockReserved(new StockReservedEvent(5L));
        verify(repository, never()).settle(eq(5L), eq(OrderStatus.REJECTED), any());

        listener.onStockShortage(new StockShortageEvent(6L, 1L, 1, 0));
        verify(repository, never()).settle(eq(6L), eq(OrderStatus.CONFIRMED), any());
    }
}