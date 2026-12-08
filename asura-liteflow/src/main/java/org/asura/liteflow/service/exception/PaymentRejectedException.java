package org.asura.liteflow.service.exception;

import org.springframework.http.HttpStatus;

import java.math.BigDecimal;

/** 支付渠道拒付：超过单笔限额。演示"链走到一半失败 → 已执行组件回滚"。 */
public class PaymentRejectedException extends OrderFlowException {

    private final BigDecimal amount;
    private final BigDecimal limit;

    public PaymentRejectedException(BigDecimal amount, BigDecimal limit) {
        super(HttpStatus.CONFLICT, "支付被拒：金额 " + amount + " 超过单笔限额 " + limit);
        this.amount = amount;
        this.limit = limit;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public BigDecimal getLimit() {
        return limit;
    }
}
