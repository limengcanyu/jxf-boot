package org.asura.ddd.structure.order.web;

import org.asura.ddd.structure.order.application.OrderService;
import org.asura.ddd.structure.order.application.dto.PlaceOrderCommand;
import org.asura.ddd.structure.order.domain.model.Order;
import org.asura.ddd.structure.order.domain.model.OrderItem;
import org.asura.ddd.structure.order.domain.model.OrderStatus;
import org.asura.ddd.structure.order.domain.model.ShippingAddress;
import org.asura.ddd.structure.order.web.dto.OrderLineRequest;
import org.asura.ddd.structure.order.web.dto.OrderResponse;
import org.asura.ddd.structure.order.web.dto.PlaceOrderRequest;
import org.asura.ddd.structure.order.web.dto.ShippingAddressRequest;
import org.asura.ddd.structure.shared.model.PageResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 订单接口：请求体翻译成命令、各状态端点各调各的用例。 */
class OrderControllerTest {

    private OrderService service;
    private OrderController controller;

    @BeforeEach
    void setUp() {
        service = mock(OrderService.class);
        controller = new OrderController(service);
    }

    @Test
    void placeTranslatesRequestIntoCommand() {
        when(service.place(any())).thenReturn(order(OrderStatus.PENDING));

        OrderResponse response = controller.place(placeRequest());

        assertThat(response.status()).isEqualTo("PENDING");
        assertThat(response.statusDescription()).isEqualTo("待确认");
        assertThat(response.items()).hasSize(1);
        assertThat(response.items().get(0).subtotal()).isEqualByComparingTo("798.00");
        assertThat(response.shippingAddress().zipCode()).isEqualTo("310000");

        ArgumentCaptor<PlaceOrderCommand> captor = ArgumentCaptor.forClass(PlaceOrderCommand.class);
        verify(service).place(captor.capture());
        assertThat(captor.getValue().userId()).isEqualTo("u1");
        assertThat(captor.getValue().lines()).hasSize(1);
        assertThat(captor.getValue().lines().get(0).quantity()).isEqualTo(2);
        assertThat(captor.getValue().shippingAddress().detail()).isEqualTo("文三路 100 号");
    }

    @Test
    void getReturnsOrderView() {
        when(service.require("o1")).thenReturn(order(OrderStatus.PAID));

        OrderResponse response = controller.get("o1");

        assertThat(response.id()).isEqualTo("o1");
        assertThat(response.totalAmount()).isEqualByComparingTo("798.00");
    }

    @Test
    void searchPassesFiltersThrough() {
        when(service.search(eq("u1"), eq(OrderStatus.PAID), eq(1), eq(20)))
                .thenReturn(new PageResult<>(List.of(order(OrderStatus.PAID)), 1, 20, 1));

        PageResult<OrderResponse> page = controller.search("u1", OrderStatus.PAID, 1, 20);

        assertThat(page.items()).hasSize(1);
        assertThat(page.items().get(0).status()).isEqualTo("PAID");
    }

    @Test
    void eachTransitionEndpointCallsItsOwnUseCase() {
        when(service.confirm("o1")).thenReturn(order(OrderStatus.CONFIRMED));
        when(service.pay("o1")).thenReturn(order(OrderStatus.PAID));
        when(service.ship("o1")).thenReturn(order(OrderStatus.SHIPPED));
        when(service.complete("o1")).thenReturn(order(OrderStatus.COMPLETED));
        when(service.cancel("o1")).thenReturn(order(OrderStatus.CANCELLED));

        assertThat(controller.confirm("o1").status()).isEqualTo("CONFIRMED");
        assertThat(controller.pay("o1").status()).isEqualTo("PAID");
        assertThat(controller.ship("o1").status()).isEqualTo("SHIPPED");
        assertThat(controller.complete("o1").status()).isEqualTo("COMPLETED");
        assertThat(controller.cancel("o1").status()).isEqualTo("CANCELLED");

        verify(service).confirm("o1");
        verify(service).pay("o1");
        verify(service).ship("o1");
        verify(service).complete("o1");
        verify(service).cancel("o1");
    }

    private static PlaceOrderRequest placeRequest() {
        return new PlaceOrderRequest("u1",
                new ShippingAddressRequest("浙江省", "杭州市", "西湖区", "文三路 100 号", "310000"),
                List.of(new OrderLineRequest("p1", 2)));
    }

    private static Order order(OrderStatus status) {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        return Order.reconstruct("o1", "u1",
                new ShippingAddress("浙江省", "杭州市", "西湖区", "文三路 100 号", "310000"), status,
                List.of(OrderItem.reconstruct("l1", "p1", "机械键盘", new BigDecimal("399.00"), 2)), now, now);
    }
}