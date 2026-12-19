package org.asura.liteflow.flow;

import com.yomahub.liteflow.annotation.LiteflowComponent;
import com.yomahub.liteflow.core.NodeComponent;
import org.asura.liteflow.domain.OrderContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 审计留痕。真实实现写审计表或投递消息，这里只记日志。
 */
@LiteflowComponent(id = "audit", name = "审计留痕")
public class AuditComponent extends NodeComponent {

    private static final Logger log = LoggerFactory.getLogger(AuditComponent.class);

    @Override
    public void process() {
        OrderContext context = getContextBean(OrderContext.class);
        log.info("审计：orderNo={} sku={} qty={} 应付={}",
                context.getOrderNo(), context.getSkuId(), context.getQuantity(), context.getPayableAmount());
        context.markExecuted("audit");
    }
}
