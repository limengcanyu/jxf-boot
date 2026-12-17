package org.asura.liteflow.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

/**
 * 下单成功通知网关（模拟）。
 * <p>
 * 它代表"支付成功之后才发生的旁路动作"——短信、推送、IM、审计上报。这类调用的共性：
 * <b>失败不该影响已经成单、已经扣款的交易</b>，只能记下来重试或人工补发。
 * {@code demo.notify.fail=true} 用来演示"通知挂了但订单照成"这条路径。
 */
@Service
public class NotificationGateway {

    private static final Logger log = LoggerFactory.getLogger(NotificationGateway.class);

    private final boolean failAlways;

    public NotificationGateway(@Value("${demo.notify.fail:false}") boolean failAlways) {
        this.failAlways = failAlways;
    }

    /**
     * 发通知。模拟网关不可达时抛 {@link IllegalStateException}——调用方（{@code NotifyComponent}）
     * 必须吞掉它，因为此时钱已经付了，不能把主管道打回"失败"再触发补偿。
     */
    public void send(String orderNo, BigDecimal payableAmount) {
        if (failAlways) {
            throw new IllegalStateException("通知网关不可达（demo.notify.fail=true）");
        }
        log.info("已发送下单成功通知 orderNo={} 应付={}", orderNo, payableAmount);
    }
}