package org.asura.statemachine.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import org.asura.statemachine.domain.Order;
import org.asura.statemachine.domain.OrderEvent;
import org.asura.statemachine.domain.OrderStatus;
import org.asura.statemachine.exception.UnknownEventException;
import org.asura.statemachine.service.OrderStateMachineService;
import org.asura.statemachine.web.dto.CreateOrderRequest;
import org.asura.statemachine.web.dto.OrderEventView;
import org.asura.statemachine.web.dto.OrderView;
import org.asura.statemachine.web.dto.TransitionRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * 控制器：只做事件解析与 DTO 映射，不做状态判断。
 *
 * <p>事件串的解析放在这里是刻意的 —— URL 里不出现具体事件（没有 /pay、/ship），
 * 加一个转移不用改接口。</p>
 */
class OrderControllerTest {

    private final OrderStateMachineService orderService = mock(OrderStateMachineService.class);
    private final OrderController controller = new OrderController(orderService);

    private static Order order(String id, OrderStatus status) {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        return new Order(id, "NO-" + id, status, "alice", "备注", now, now);
    }

    @Test
    @DisplayName("创建：201 + Location 指向新订单，body 是订单视图")
    void createReturnsLocation() {
        when(orderService.create("NO-1", "alice", null)).thenReturn(order("o-1", OrderStatus.CREATED));

        ResponseEntity<OrderView> response = controller.create(
                new CreateOrderRequest("NO-1", "alice", null),
                UriComponentsBuilder.fromUriString("http://localhost"));

        assertThat(response.getStatusCode().value()).isEqualTo(201);
        assertThat(response.getHeaders().getLocation()).hasToString("http://localhost/api/orders/o-1");
        assertThat(response.getBody().orderId()).isEqualTo("o-1");
        assertThat(response.getBody().status()).isEqualTo("CREATED");
    }

    @Test
    @DisplayName("列表：逐个映射成视图，空表返回空列表")
    void listMapsAll() {
        when(orderService.findAll()).thenReturn(List.of(
                order("o-1", OrderStatus.CREATED), order("o-2", OrderStatus.PAID)));

        assertThat(controller.list()).extracting(OrderView::orderId).containsExactly("o-1", "o-2");
    }

    @Test
    @DisplayName("查单个：404 由 service 抛，控制器不 catch")
    void getDelegates() {
        when(orderService.get("o-1")).thenReturn(order("o-1", OrderStatus.SHIPPED));

        assertThat(controller.get("o-1").statusDescription()).isEqualTo("已发货");
    }

    @Test
    @DisplayName("可执行事件：同时给出代码与中文描述，前端不用内置状态字典")
    void allowedEventsExposeDescription() {
        when(orderService.allowedEvents("o-1")).thenReturn(List.of(OrderEvent.PAY, OrderEvent.CANCEL));

        assertThat(controller.allowedEvents("o-1"))
                .containsExactly(new OrderEventView("PAY", "支付"), new OrderEventView("CANCEL", "取消"));
    }

    @Test
    @DisplayName("发事件：事件串大小写不敏感，解析后交给 service")
    void sendEventParsesCaseInsensitively() {
        when(orderService.sendEvent("o-1", OrderEvent.PAY)).thenReturn(order("o-1", OrderStatus.PAID));

        OrderView view = controller.sendEvent("o-1", new TransitionRequest(" pay "));

        assertThat(view.status()).isEqualTo("PAID");
        verify(orderService).sendEvent("o-1", OrderEvent.PAY);
    }

    @Test
    @DisplayName("发事件：未知事件在控制器就拦下，不会打到 service")
    void sendEventRejectsUnknown() {
        assertThatThrownBy(() -> controller.sendEvent("o-1", new TransitionRequest("TELEPORT")))
                .isInstanceOf(UnknownEventException.class);

        verify(orderService, never()).sendEvent(any(), any());
    }
}