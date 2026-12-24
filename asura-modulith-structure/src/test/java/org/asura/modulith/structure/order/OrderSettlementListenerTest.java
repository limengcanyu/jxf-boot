package org.asura.modulith.structure.order;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.asura.modulith.structure.shared.event.StockReservedEvent;
import org.asura.modulith.structure.shared.event.StockShortageEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import static org.assertj.core.api.Assertions.assertThat;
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
 * <p>三个必须成立的行为：状态迁移只从 PENDING 出发（重复投递不能把已确认的订单改掉）；
 * 拒绝原因要用库存模块给的原因（"库存不足" 和 "商品不存在" 对客服是两件事）；
 * 老事件没有原因时回落成"库存不足"，不能写出 {null：商品 …}。
 */
class OrderSettlementListenerTest {

    private final OrderRepository repository = mock(OrderRepository.class);
    private final OrderSettlementListener listener = new OrderSettlementListener(repository);

    private ListAppender<ILoggingEvent> attachAppender() {
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        ((Logger) LoggerFactory.getLogger(OrderSettlementListener.class)).addAppender(appender);
        return appender;
    }

    @Test
    @DisplayName("确认事件影响 0 行时只打「忽略」，不能打「已确认」——否则运维看到订单已确认、状态却没变")
    void doesNotClaimConfirmedWhenNothingUpdated() {
        when(repository.settle(anyLong(), any(), any())).thenReturn(0);
        ListAppender<ILoggingEvent> appender = attachAppender();

        listener.onStockReserved(new StockReservedEvent(1L));

        assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage)
                .anyMatch(message -> message.contains("忽略库存确认事件"))
                .noneMatch(message -> message.contains("已确认"));
    }

    @Test
    @DisplayName("库存不足事件影响 0 行时只打「忽略」，不能打「已拒绝」——同一个订单重复投递不能被记两次")
    void doesNotClaimRejectedWhenNothingUpdated() {
        when(repository.settle(anyLong(), any(), any())).thenReturn(0);
        ListAppender<ILoggingEvent> appender = attachAppender();

        listener.onStockShortage(new StockShortageEvent(1L, 2L, 9, 2, "库存不足"));

        assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage)
                .anyMatch(message -> message.contains("忽略库存不足事件"))
                .noneMatch(message -> message.contains("已拒绝"));
    }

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
        assertThatCode(() -> listener.onStockShortage(new StockShortageEvent(1L, 2L, 9, 2, "库存不足")))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("库存不足：订单变 REJECTED，原因里带需要数量与可用数量")
    void settlesToRejectedWithReason() {
        when(repository.settle(1L, OrderStatus.REJECTED,
                "库存不足：商品 2 需要 9，可用 2")).thenReturn(1);

        listener.onStockShortage(new StockShortageEvent(1L, 2L, 9, 2, "库存不足"));

        verify(repository).settle(1L, OrderStatus.REJECTED,
                "库存不足：商品 2 需要 9，可用 2");
    }

    @Test
    @DisplayName("商品不存在：拒绝原因照抄库存模块给出的原因，不能一律写成库存不足")
    void keepsCauseFromInventory() {
        when(repository.settle(anyLong(), any(), any())).thenReturn(1);

        listener.onStockShortage(new StockShortageEvent(3L, 404L, 1, 0, "商品不存在"));

        verify(repository).settle(3L, OrderStatus.REJECTED, "商品不存在：商品 404 需要 1，可用 0");
    }

    @Test
    @DisplayName("老事件没有原因是 null：回落成库存不足；空白原因同样回落")
    void fallsBackWhenCauseMissing() {
        when(repository.settle(anyLong(), any(), any())).thenReturn(1);

        listener.onStockShortage(new StockShortageEvent(4L, 2L, 1, 0, null));
        verify(repository).settle(4L, OrderStatus.REJECTED, "库存不足：商品 2 需要 1，可用 0");

        listener.onStockShortage(new StockShortageEvent(5L, 2L, 1, 0, "  "));
        verify(repository).settle(5L, OrderStatus.REJECTED, "库存不足：商品 2 需要 1，可用 0");
    }

    @Test
    @DisplayName("确认事件不会顺手去拒绝，反之亦然")
    void eventsDoNotCrossTalk() {
        when(repository.settle(anyLong(), any(), any())).thenReturn(1);

        listener.onStockReserved(new StockReservedEvent(5L));
        verify(repository, never()).settle(eq(5L), eq(OrderStatus.REJECTED), any());

        listener.onStockShortage(new StockShortageEvent(6L, 1L, 1, 0, "库存不足"));
        verify(repository, never()).settle(eq(6L), eq(OrderStatus.CONFIRMED), any());
    }
}