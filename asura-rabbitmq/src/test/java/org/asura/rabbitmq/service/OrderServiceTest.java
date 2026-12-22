package org.asura.rabbitmq.service;

import org.asura.rabbitmq.config.RabbitTopology;
import org.asura.rabbitmq.domain.Order;
import org.asura.rabbitmq.domain.OrderMessage;
import org.asura.rabbitmq.domain.OrderStatus;
import org.asura.rabbitmq.exception.OrderNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 订单服务：先落库再发消息的顺序，与消息体的字段裁剪，都是能靠测试钉住的决策。
 */
class OrderServiceTest {

    private final ReliablePublisher publisher = mock(ReliablePublisher.class);
    private final OrderService service = new OrderService(publisher);

    @Test
    @DisplayName("下单：落库 + 按 order.created 发事件，消息体只带消费方要的字段")
    void createPersistsThenPublishes() {
        when(publisher.publish(any(), any(), any())).thenReturn("msg-1");

        Order order = service.create("机械键盘", 2, new BigDecimal("399.00"));

        assertThat(order.id()).isNotBlank();
        assertThat(order.status()).isEqualTo(OrderStatus.CREATED);
        assertThat(service.require(order.id())).isSameAs(order);

        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(publisher).publish(eq(RabbitTopology.ORDER_EXCHANGE), eq(RabbitTopology.ORDER_ROUTING_KEY),
                payload.capture());
        assertThat(payload.getValue())
                .as("发出去的是消息体而不是实体")
                .isEqualTo(new OrderMessage(order.id(), "机械键盘", 2, new BigDecimal("399.00")));
    }

    @Test
    @DisplayName("发布失败：异常上抛，且订单从内存撤回——接口 503 又不给 id，留下没人推进的孤儿单比丢掉更糟")
    void createRollsBackWhenPublishFails() {
        when(publisher.publish(any(), any(), any()))
                .thenThrow(new org.asura.rabbitmq.exception.MessagePublishException("broker 拒绝接收消息"));

        assertThatThrownBy(() -> service.create("机械键盘", 1, BigDecimal.ONE))
                .isInstanceOf(org.asura.rabbitmq.exception.MessagePublishException.class);

        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(publisher).publish(any(), any(), payload.capture());
        String orphanId = ((org.asura.rabbitmq.domain.OrderMessage) payload.getValue()).orderId();
        assertThatThrownBy(() -> service.require(orphanId))
                .as("发送失败的订单不能留在内存里")
                .isInstanceOf(OrderNotFoundException.class);
    }

    @Test
    @DisplayName("查不到订单抛 OrderNotFoundException，供异常处理器映射 404")
    void requireUnknownOrderThrows() {
        assertThatThrownBy(() -> service.require("missing"))
                .isInstanceOf(OrderNotFoundException.class)
                .hasMessageContaining("missing");
    }

    @Test
    @DisplayName("库存结果推进状态；订单不存在时返回 false（消息早到/订单已清理都可能）")
    void stockResultUpdatesStatusWhenPresent() {
        Order order = createOrder();

        assertThat(service.markStockConfirmed(order.id())).isTrue();
        assertThat(service.require(order.id()).status()).isEqualTo(OrderStatus.STOCK_CONFIRMED);

        assertThat(service.markStockFailed(order.id())).isTrue();
        assertThat(service.require(order.id()).status()).isEqualTo(OrderStatus.STOCK_FAILED);

        // 不存在的订单不抛异常，但要返回 false：调用方据此打 WARN，而不是照常"已确认"
        assertThat(service.markStockConfirmed("ghost")).isFalse();
        assertThat(service.markStockFailed("ghost")).isFalse();

        verify(publisher, times(1)).publish(any(), any(), any());
    }

    @Test
    @DisplayName("clear 只清内存数据，方便测试与演示重复跑")
    void clearRemovesAllOrders() {
        Order order = createOrder();

        service.clear();

        assertThatThrownBy(() -> service.require(order.id())).isInstanceOf(OrderNotFoundException.class);
    }

    private Order createOrder() {
        when(publisher.publish(any(), any(), any())).thenReturn("msg-1");
        return service.create("鼠标", 1, new BigDecimal("99.00"));
    }
}