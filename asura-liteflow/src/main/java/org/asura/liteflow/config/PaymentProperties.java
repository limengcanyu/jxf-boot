package org.asura.liteflow.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;

/**
 * 支付渠道配置。限额从配置来，不要散在代码里写死——测试和线上规则常常不同。
 */
@ConfigurationProperties(prefix = "demo.payment")
public record PaymentProperties(BigDecimal singleLimit) {

    public PaymentProperties {
        if (singleLimit == null) {
            singleLimit = new BigDecimal("5000");
        }
    }
}