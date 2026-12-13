package org.asura.temporal;

import org.junit.jupiter.api.Test;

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

        assertThat(controller.getOrder("o-1")).isSameAs(info);
        verify(orderService).getByOrderId("o-1");
    }

    @Test
    void returnsNullWhenMissing() {
        when(orderService.getByOrderId("nope")).thenReturn(null);

        assertThat(controller.getOrder("nope")).isNull();
    }
}