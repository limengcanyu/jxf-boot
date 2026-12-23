package org.asura.liteflow.service;

import org.asura.liteflow.domain.OrderContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 默认审计实现：只打一行日志。真实项目换成写审计表或投递消息的实现即可，
 * 组件那边不用改。
 */
@Service
public class Slf4jAuditRecorder implements AuditRecorder {

    private static final Logger log = LoggerFactory.getLogger(Slf4jAuditRecorder.class);

    @Override
    public void record(OrderContext context) {
        log.info("审计：orderNo={} sku={} qty={} 应付={}",
                context.getOrderNo(), context.getSkuId(), context.getQuantity(), context.getPayableAmount());
    }
}