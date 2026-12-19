package org.asura.resilience4j.exception;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link RecordFailurePredicate} 的纯单元测试：它决定了熔断器"什么算失败"，
 * 判错会让熔断器要么永不打开、要么把正常业务拒绝也算进去。
 */
class RecordFailurePredicateTest {

    private final RecordFailurePredicate predicate = new RecordFailurePredicate();

    @Test
    void businessExceptionIsNotRecordedAsFailure() {
        assertFalse(predicate.test(new BusinessException("余额不足")),
                "业务拒绝是预期内的结果，不该拉高失败率把熔断器打开");
    }

    @Test
    void technicalExceptionsAreRecordedAsFailure() {
        assertTrue(predicate.test(new java.io.IOException("连接被重置")));
        assertTrue(predicate.test(new java.util.concurrent.TimeoutException("下游超时")));
        assertTrue(predicate.test(new IllegalStateException("状态异常")));
    }

    @Test
    void subclassesOfBusinessExceptionAreAlsoIgnored() {
        class PaymentRejected extends BusinessException {
            PaymentRejected() {
                super("支付被拒");
            }
        }
        assertFalse(predicate.test(new PaymentRejected()),
                "子类同样属于业务拒绝，按 instanceof 判断应一并排除");
    }
}
