package org.asura.rabbitmq.listener;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.asura.rabbitmq.domain.StockResult;
import org.asura.rabbitmq.service.IdempotencyStore;
import org.asura.rabbitmq.service.OrderService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 订单侧监听器：库存结果决定订单往下走还是标记失败，重复消息不能把状态改回去。
 */
class StockResultListenerTest {

    private final OrderService orderService = mock(OrderService.class);
    private final IdempotencyStore store = mock(IdempotencyStore.class);
    private final StockResultListener listener = new StockResultListener(orderService, store);

    private ListAppender<ILoggingEvent> attachAppender() {
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        ((Logger) LoggerFactory.getLogger(StockResultListener.class)).addAppender(appender);
        return appender;
    }

    @Test
    @DisplayName("库存成功：订单置为 STOCK_CONFIRMED 并记幂等键")
    void successMarksConfirmed() {
        when(store.isProcessed("msg-1")).thenReturn(false);
        when(orderService.markStockConfirmed("order-1")).thenReturn(true);

        listener.onStockResult(new StockResult("order-1", true, "库存扣减成功"), "msg-1");

        verify(orderService).markStockConfirmed("order-1");
        verify(store).markProcessed("msg-1");
    }

    @Test
    @DisplayName("库存失败：订单置为 STOCK_FAILED（补偿任务据此介入）")
    void failureMarksFailed() {
        when(store.isProcessed("msg-2")).thenReturn(false);
        when(orderService.markStockFailed("order-2")).thenReturn(true);

        listener.onStockResult(new StockResult("order-2", false, "库存不足"), "msg-2");

        verify(orderService).markStockFailed("order-2");
        verify(store).markProcessed("msg-2");
    }

    @Test
    @DisplayName("重复投递：跳过，既不推进也不标记")
    void duplicateIsSkipped() {
        when(store.isProcessed("msg-3")).thenReturn(true);

        listener.onStockResult(new StockResult("order-3", true, "ok"), "msg-3");

        verify(orderService, never()).markStockConfirmed(anyString());
        verify(orderService, never()).markStockFailed(anyString());
        verify(store, never()).markProcessed(anyString());
    }

    @Test
    @DisplayName("状态推进抛异常：幂等键不落，重试仍会重跑（不会静默丢消息）")
    void exceptionLeavesMessageUnprocessed() {
        when(store.isProcessed("msg-4")).thenReturn(false);
        org.mockito.Mockito.doThrow(new IllegalStateException("db down"))
                .when(orderService).markStockConfirmed("order-4");

        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> listener.onStockResult(new StockResult("order-4", true, "ok"), "msg-4"))
                .isInstanceOf(IllegalStateException.class);

        verify(store, never()).markProcessed(anyString());
    }
    @Test
    @DisplayName("订单已不在：状态没推进也要打 WARN，别把「没命中」当成「已确认」")
    void missingOrderIsWarnedButMessageStillMarked() {
        when(store.isProcessed("msg-5")).thenReturn(false);
        when(orderService.markStockConfirmed("ghost")).thenReturn(false);

        ListAppender<ILoggingEvent> appender = attachAppender();

        listener.onStockResult(new StockResult("ghost", true, "库存扣减成功"), "msg-5");

        verify(store).markProcessed("msg-5");
        assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage)
                .anyMatch(message -> message.contains("库存结果没有对应订单") && message.contains("ghost"));
    }

    @Test
    @DisplayName("状态推进成功时绝不能打「没有对应订单」，否则同一批日志里成功和失败分不清")
    void successfulApplyIsNotWarned() {
        when(store.isProcessed("msg-6")).thenReturn(false);
        when(orderService.markStockConfirmed("real")).thenReturn(true);
        ListAppender<ILoggingEvent> appender = attachAppender();

        listener.onStockResult(new StockResult("real", true, "库存扣减成功"), "msg-6");

        assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage)
                .noneMatch(message -> message.contains("库存结果没有对应订单"));
    }

}