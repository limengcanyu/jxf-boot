package org.asura.temporal;

import org.asura.temporal.exception.PaymentFailedException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 活动实现的纯单元测试：验证它只是把调用转给 {@link PaymentClient}，不含额外逻辑。 */
class OrderActivityImplTest {

    private final OrderActivityImpl activity = new OrderActivityImpl(new PaymentClient());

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
    void initiateRefundIsIdempotent() {
        // 只验证不会抛异常：退款接口本身要保证幂等，重复调用不应该炸
        activity.initiateRefund("order-1");
        activity.initiateRefund("order-1");
    }
}
