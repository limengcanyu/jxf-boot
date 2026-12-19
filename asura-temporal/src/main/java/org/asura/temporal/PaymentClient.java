package org.asura.temporal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.asura.temporal.exception.PaymentFailedException;
import org.springframework.stereotype.Component;

/**
 * 模拟第三方支付网关。
 *
 * <p>原实现用 {@code Math.random() < 0.3} 决定是否抛"网络超时"——同一个订单号可能这次成功下次失败，
 * 既没法写断言，也让线上问题无法复现。这里改成<b>由订单号决定结果</b>（含 {@code fail} 即失败），
 * 行为可预期、可测试。真实项目里替换成 HTTP 调用即可。
 */
@Component
public class PaymentClient {

    private static final Logger log = LoggerFactory.getLogger(PaymentClient.class);

    /** 超过这个金额的订单需要人工风控审批。 */
    public static final double RISK_THRESHOLD = 1000.0;

    /**
     * 扣款。失败时抛 {@link PaymentFailedException}，由工作流捕获后进入退款确认。
     *
     * @throws PaymentFailedException 支付网关返回失败
     */
    public void charge(String orderId, double amount) {
        log.info("调用支付网关扣款，订单号：{}，金额：{}", orderId, amount);
        if (orderId == null || orderId.contains("fail")) {
            throw new PaymentFailedException("支付网关拒绝交易，订单号：" + orderId);
        }
    }

    /**
     * 风控审核。金额未超阈值的订单直接放行。
     *
     * @return 是否通过
     */
    public boolean riskCheck(String orderId, double amount) {
        if (amount <= RISK_THRESHOLD) {
            return true;
        }
        log.info("大额订单进入风控审核，订单号：{}，金额：{}", orderId, amount);
        return orderId != null && !orderId.contains("riskfail");
    }
}
