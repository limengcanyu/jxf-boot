package org.asura.rabbitmq.web;

import org.asura.rabbitmq.domain.Order;
import org.asura.rabbitmq.domain.OrderStatus;
import org.asura.rabbitmq.exception.BlankNoticeException;
import org.asura.rabbitmq.exception.OrderNotFoundException;
import org.asura.rabbitmq.service.OrderService;
import org.asura.rabbitmq.service.ReliablePublisher;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.ResponseStatus;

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
 * 控制器的直接单元测试：状态码注解与返回值映射，不起 MVC。
 */
class OrderControllerTest {

    private final OrderService orderService = mock(OrderService.class);
    private final ReliablePublisher publisher = mock(ReliablePublisher.class);
    private final OrderController controller = new OrderController(orderService, publisher);

    @Test
    @DisplayName("下单返回 202 语义（@ResponseStatus），业务交给 service")
    void createIsAccepted() throws Exception {
        when(orderService.create(eq("键盘"), eq(1), any()))
                .thenReturn(new Order("o-1", "键盘", 1, BigDecimal.ONE, OrderStatus.CREATED));

        Order order = controller.create(new org.asura.rabbitmq.web.dto.CreateOrderRequest("键盘", 1, BigDecimal.ONE));

        assertThat(order.id()).isEqualTo("o-1");
        assertThat(OrderController.class.getMethod("create", org.asura.rabbitmq.web.dto.CreateOrderRequest.class)
                .getAnnotation(ResponseStatus.class).value().value()).isEqualTo(202);
    }

    @Test
    @DisplayName("查详情：有则返回，无则把 404 异常抛给异常处理器")
    void getReturnsOrderOrThrows() {
        when(orderService.require("o-1"))
                .thenReturn(new Order("o-1", "键盘", 1, BigDecimal.ONE, OrderStatus.CREATED));
        when(orderService.require("ghost")).thenThrow(new OrderNotFoundException("ghost"));

        assertThat(controller.get("o-1").id()).isEqualTo("o-1");
        assertThatThrownBy(() -> controller.get("ghost"))
                .isInstanceOf(OrderNotFoundException.class)
                .hasMessageContaining("ghost");
    }

    @Test
    @DisplayName("广播走 fanout：路由键为空，返回 broker 确认的 messageId")
    void broadcastUsesFanoutWithEmptyRoutingKey() {
        when(publisher.publish("asura.notice.exchange", "", "订单已发货")).thenReturn("msg-9");

        OrderController.NoticeResult result = controller.broadcast("订单已发货");

        assertThat(result.messageId()).isEqualTo("msg-9");
        verify(publisher).publish("asura.notice.exchange", "", "订单已发货");
    }
    @Test
    @DisplayName("空白广播：直接拒，不往 broker 里塞空消息")
    void blankBroadcastIsRejected() {
        assertThatThrownBy(() -> controller.broadcast("   "))
                .isInstanceOf(BlankNoticeException.class)
                .hasMessageContaining("广播内容不能为空");

        verify(publisher, never()).publish(anyString(), anyString(), any());
    }

}