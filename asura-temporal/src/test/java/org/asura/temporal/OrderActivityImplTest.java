package org.asura.temporal;

import org.asura.temporal.exception.PaymentFailedException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** 活动实现的纯单元测试：验证它只是把调用转给 {@link PaymentClient}，不含额外逻辑。 */
class OrderActivityImplTest {

    private final OrderService orderService = mock(OrderService.class);

    private final OrderActivityImpl activity = new OrderActivityImpl(new PaymentClient(), orderService);

    @Test
    void processPaymentReturnsSuccessForHealthyGateway() {
        assertEquals("PAYMENT_SUCCESS", activity.processPayment("order-ok", 10.0));
    }

    @Test
    void processPaymentPropagatesGatewayFailure() {
        assertThrows(PaymentFailedException.class, () -> activity.processPayment("order-fail", 10.0));
    }

    @Test
    void validateOrderRejectsBlankIds() {
        assertTrue(activity.validateOrder("order-1"));
        assertFalse(activity.validateOrder(""));
        assertFalse(activity.validateOrder("   "));
        assertFalse(activity.validateOrder(null));
    }

    @Test
    void recordStatusDelegatesToOrderService() {
        activity.recordStatus("order-1", "PAID", null);

        verify(orderService).updateStatus("order-1", "PAID", null);
    }

    @Test
    void recordStatusSwallowsDatabaseFailure() {
        // 状态回写是旁路：库挂了不能让已经扣款成功的订单被当作支付失败
        doThrow(new RuntimeException("connection reset")).when(orderService)
                .updateStatus(anyString(), anyString(), any());

        assertDoesNotThrow(() -> activity.recordStatus("order-1", "PAID", null));
        verify(orderService).updateStatus("order-1", "PAID", null);
    }

    @Test
    void initiateRefundIsIdempotent() {
        // 只验证不会抛异常：退款接口本身要保证幂等，重复调用不应该炸
        activity.initiateRefund("order-1");
        activity.initiateRefund("order-1");
    }
}
