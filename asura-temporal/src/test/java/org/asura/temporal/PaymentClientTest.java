package org.asura.temporal;

import org.asura.temporal.exception.PaymentFailedException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link PaymentClient} 的纯单元测试——它就是一个普通 Spring bean，不需要任何 Temporal 运行时。 */
class PaymentClientTest {

    private final PaymentClient paymentClient = new PaymentClient();

    @Test
    void chargeSucceedsForNormalOrder() {
        assertDoesNotThrow(() -> paymentClient.charge("order-001", 66.0));
    }

    @Test
    void chargeFailsWhenOrderIdMarksFailure() {
        PaymentFailedException ex = assertThrows(PaymentFailedException.class,
                () -> paymentClient.charge("order-fail-001", 66.0));
        assertTrue(ex.getMessage().contains("order-fail-001"), "异常信息要带上订单号，便于排查");
    }

    @Test
    void chargeRejectsNullOrderId() {
        assertThrows(PaymentFailedException.class, () -> paymentClient.charge(null, 1.0));
    }

    @Test
    void riskCheckPassesSmallAmountWithoutInspection() {
        assertTrue(paymentClient.riskCheck("any-order", PaymentClient.RISK_THRESHOLD));
        assertTrue(paymentClient.riskCheck("riskfail-order", PaymentClient.RISK_THRESHOLD),
                "等于阈值的订单不需要风控，订单号里带 riskfail 也应放行");
    }

    @Test
    void riskCheckRejectsLargeAmountWithRiskFailMarker() {
        assertFalse(paymentClient.riskCheck("riskfail-large", 5000.0));
        assertTrue(paymentClient.riskCheck("normal-large", 5000.0));
    }

    @Test
    void riskCheckRejectsLargeAmountWithoutOrderId() {
        // 没有订单号就无法做风控，宁可拒绝也不能放行
        assertFalse(paymentClient.riskCheck(null, 5000.0));
    }
}
