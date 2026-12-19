package org.asura.temporal;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 按订单号查落库记录，一层透传。 */
class OrderQueryControllerTest {

    private final OrderService orderService = mock(OrderService.class);
    private final OrderQueryController controller = new OrderQueryController(orderService);

    @Test
    void returnsRecordFromService() {
        OrderInfo info = new OrderInfo();
        info.setOrderId("o-1");
        when(orderService.getByOrderId("o-1")).thenReturn(info);

        var response = controller.getOrder("o-1");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isSameAs(info);
        verify(orderService).getByOrderId("o-1");
    }

    @Test
    void returns404WhenMissing() {
        when(orderService.getByOrderId("nope")).thenReturn(null);

        // 200 + 空 body 会被前端当成"状态为空的订单"，必须明确 404
        assertThat(controller.getOrder("nope").getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(controller.getOrder("nope").getBody()).isNull();
    }
}