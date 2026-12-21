package org.asura.modulith.structure.order;

import org.asura.modulith.structure.order.dto.OrderView;
import org.asura.modulith.structure.order.dto.PlaceOrderRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 订单接口：请求体原样转给用例，视图字段一一对上。 */
class OrderControllerTest {

    private final OrderService service = mock(OrderService.class);
    private final OrderController controller = new OrderController(service);

    @Test
    @DisplayName("下单：Controller 只做转发，状态由用例决定")
    void placeDelegatesToService() {
        PlaceOrderRequest request = new PlaceOrderRequest(1L, 2L, 3);
        when(service.place(request)).thenReturn(
                new OrderView(9L, 1L, 2L, 3, OrderStatus.PENDING, null));

        ResponseEntity<OrderView> response = controller.place(request);

        // 202 + Location：调用方拿地址回来查结果，不用自己拼 /api/orders/{id}
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(response.getHeaders().getLocation()).hasToString("/api/orders/9");
        OrderView view = response.getBody();
        assertThat(view).isNotNull();
        assertThat(view.orderId()).isEqualTo(9L);
        assertThat(view.status()).isEqualTo(OrderStatus.PENDING);
        assertThat(view.rejectReason()).isNull();
        verify(service).place(request);
    }

    @Test
    @DisplayName("详情：拒绝原因原样带出，前端不用再查一次")
    void getReturnsRejectReason() {
        when(service.require(9L)).thenReturn(
                new OrderView(9L, 1L, 2L, 3, OrderStatus.REJECTED, "库存不足：商品 2 需要 3，可用 0"));

        OrderView view = controller.get(9L);

        assertThat(view.status()).isEqualTo(OrderStatus.REJECTED);
        assertThat(view.rejectReason()).contains("可用 0");
    }
}