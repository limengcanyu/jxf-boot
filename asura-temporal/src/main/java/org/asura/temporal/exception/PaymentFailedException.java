package org.asura.temporal.exception;

/**
 * 支付网关扣款失败。
 *
 * <p>属于业务可预期的失败（余额不足、风控拒绝、渠道超时），工作流捕获后转人工退款确认。
 */
public class PaymentFailedException extends RuntimeException {

    public PaymentFailedException(String message) {
        super(message);
    }
}
