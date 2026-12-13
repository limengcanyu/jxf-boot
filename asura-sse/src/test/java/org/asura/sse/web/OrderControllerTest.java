package org.asura.sse.web;

import org.asura.sse.domain.OrderStatus;
import org.asura.sse.domain.OrderStatusEvent;
import org.asura.sse.exception.OrderNotFoundException;
import org.asura.sse.service.OrderEventService;
import org.asura.sse.web.dto.OrderStatusPublishedView;
import org.asura.sse.web.dto.OrderView;
import org.asura.sse.web.dto.UpdateOrderStatusRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 订单控制器：列表/详情/改状态三个端点的返回结构，就是前端渲染与"推送成功提示"的依据。
 */
class OrderControllerTest {

    private final OrderEventService service = mock(OrderEventService.class);
    private final OrderController controller = new OrderController(service);

    @Test
    @DisplayName("列表按服务返回顺序映射成视图")
    void listMapsToViews() {
        Instant now = Instant.parse("2026-12-13T08:00:00Z");
        when(service.findAll()).thenReturn(List.of(
                new OrderStatusEvent("ORD-1", "CREATED", null, now),
                new OrderStatusEvent("ORD-2", "PAID", "已付款", now)));

        List<OrderView> views = controller.list();

        assertThat(views).containsExactly(
                new OrderView("ORD-1", "CREATED", null, now),
                new OrderView("ORD-2", "PAID", "已付款", now));
    }

    @Test
    @DisplayName("详情透传；订单不存在时异常直接冒到异常处理器")
    void detailReturnsOrderOrPropagatesNotFound() {
        Instant now = Instant.parse("2026-12-13T08:00:00Z");
        when(service.find("ORD-1")).thenReturn(new OrderStatusEvent("ORD-1", "CREATED", null, now));
        when(service.find("ORD-X")).thenThrow(new OrderNotFoundException("ORD-X"));

        assertThat(controller.detail("ORD-1").status()).isEqualTo("CREATED");
        assertThatThrownBy(() -> controller.detail("ORD-X")).isInstanceOf(OrderNotFoundException.class);
    }

    @Test
    @DisplayName("改状态：把事件 id 与送达数回给调用方，前端据此提示\"已推送给 N 个页面\"")
    void updateStatusReturnsPublishedView() {
        OrderStatusEvent event = new OrderStatusEvent("ORD-1", "SHIPPED", "顺丰", Instant.now());
        when(service.updateStatus("ORD-1", OrderStatus.SHIPPED, "顺丰"))
                .thenReturn(new OrderEventService.PublishResult(event, 12L, 3));

        OrderStatusPublishedView view = controller.updateStatus("ORD-1",
                new UpdateOrderStatusRequest(OrderStatus.SHIPPED, "顺丰"));

        assertThat(view).isEqualTo(new OrderStatusPublishedView("ORD-1", "SHIPPED", 12L, 3));
        verify(service).updateStatus("ORD-1", OrderStatus.SHIPPED, "顺丰");
    }
}