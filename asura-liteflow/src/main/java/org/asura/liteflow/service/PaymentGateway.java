package org.asura.liteflow.service;

import org.asura.liteflow.config.PaymentProperties;
import org.asura.liteflow.service.exception.PaymentRejectedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

/**
 * 支付网关（模拟）。超过单笔限额即拒付——这是演示"链中途失败 + 补偿"的开关。
 */
@Service
public class PaymentGateway {

    private static final Logger log = LoggerFactory.getLogger(PaymentGateway.class);

    private final PaymentProperties properties;

    public PaymentGateway(PaymentProperties properties) {
        this.properties = properties;
    }

    public void pay(String orderNo, BigDecimal amount) {
        BigDecimal limit = properties.singleLimit();
        if (amount.compareTo(limit) > 0) {
            throw new PaymentRejectedException(amount, limit);
        }
        log.info("支付成功 orderNo={} amount={}", orderNo, amount);
    }
}