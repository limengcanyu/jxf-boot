package org.asura.rabbitmq.listener;

import org.asura.rabbitmq.config.RabbitTopology;
import org.asura.rabbitmq.domain.OrderMessage;
import org.asura.rabbitmq.domain.StockResult;
import org.asura.rabbitmq.service.IdempotencyStore;
import org.asura.rabbitmq.service.ReliablePublisher;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 库存侧监听器：三件事必须同时对——重复消息跳过、非法消息抛出去（进重试与死信）、
 * 成功了才记幂等键。
 */
class OrderCreatedListenerTest {

    private final ReliablePublisher publisher = mock(ReliablePublisher.class);
    private final IdempotencyStore store = mock(IdempotencyStore.class);
    private final OrderCreatedListener listener = new OrderCreatedListener(publisher, store);

    private static final OrderMessage MESSAGE =
            new OrderMessage("order-1", "机械键盘", 2, new BigDecimal("399.00"));

    @Test
    @DisplayName("正常消费：发库存结果 + 标记已处理")
    void publishesStockResultAndMarksProcessed() {
        when(store.isProcessed("msg-1")).thenReturn(false);

        listener.onOrderCreated(MESSAGE, "msg-1");

        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(publisher).publish(eq(RabbitTopology.STOCK_EXCHANGE), eq(RabbitTopology.STOCK_ROUTING_KEY),
                payload.capture());
        assertThat(payload.getValue()).isEqualTo(new StockResult("order-1", true, "库存扣减成功"));
        verify(store).markProcessed("msg-1");
    }

    @Test
    @DisplayName("重复投递：直接返回，不再发库存结果、不重复标记")
    void skipsDuplicateDelivery() {
        when(store.isProcessed("msg-1")).thenReturn(true);

        listener.onOrderCreated(MESSAGE, "msg-1");

        verify(publisher, never()).publish(anyString(), anyString(), any());
        verify(store, never()).markProcessed(anyString());
    }

    @Test
    @DisplayName("非法数量：抛异常交给重试与死信，绝不能吞掉，也不能标记已处理")
    void invalidQuantityThrowsAndDoesNotMarkProcessed() {
        when(store.isProcessed("msg-2")).thenReturn(false);
        OrderMessage invalid = new OrderMessage("order-2", "机械键盘", 0, BigDecimal.ONE);

        assertThatThrownBy(() -> listener.onOrderCreated(invalid, "msg-2"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("订单数量非法");

        verify(publisher, never()).publish(anyString(), anyString(), any());
        verify(store, never()).markProcessed(anyString());
    }

    @Test
    @DisplayName("发库存结果失败：异常向上抛，幂等键不落，容器重试时能重新处理")
    void publishFailureLeavesMessageUnprocessed() {
        when(store.isProcessed("msg-3")).thenReturn(false);
        when(publisher.publish(anyString(), anyString(), any()))
                .thenThrow(new IllegalStateException("broker down"));

        assertThatThrownBy(() -> listener.onOrderCreated(MESSAGE, "msg-3"))
                .isInstanceOf(IllegalStateException.class);

        verify(store, never()).markProcessed(anyString());
    }
}