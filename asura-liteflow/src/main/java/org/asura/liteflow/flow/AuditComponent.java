package org.asura.liteflow.flow;

import com.yomahub.liteflow.annotation.LiteflowComponent;
import com.yomahub.liteflow.core.NodeComponent;
import org.asura.liteflow.domain.OrderContext;
import org.asura.liteflow.service.AuditRecorder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 审计留痕。真实实现写审计表或投递消息，这里交给 {@link AuditRecorder}。
 * <p>
 * <b>和 {@code notify} 一样是旁路节点，必须自己吞掉异常。</b>它和 {@code notify} 同在一个
 * {@code WHEN} 里、同样跑在支付成功之后：如果只让 {@code notify} 降级而让 {@code audit} 冒泡，
 * LiteFlow 会把整条链判失败并逆序回滚——{@code StockComponent.rollback()} 看到 {@code paid=true}
 * 拒绝还库存，接口却返回 500，等于"钱收了、货发了、调用方以为失败"。
 * 所以这里只记 {@code bypassFailures}，由对账/重试任务补记。
 */
@LiteflowComponent(id = "audit", name = "审计留痕")
public class AuditComponent extends NodeComponent {

    private static final Logger log = LoggerFactory.getLogger(AuditComponent.class);

    private final AuditRecorder auditRecorder;

    public AuditComponent(AuditRecorder auditRecorder) {
        this.auditRecorder = auditRecorder;
    }

    @Override
    public void process() {
        OrderContext context = getContextBean(OrderContext.class);
        try {
            auditRecorder.record(context);
        } catch (RuntimeException ex) {
            // 旁路失败不是下单失败：钱已收、库存已扣，订单成立
            context.markBypassFailed("audit");
            log.error("审计留痕失败，已记录待补记 orderNo={} 原因={}", context.getOrderNo(), ex.getMessage());
        }
        context.markExecuted("audit");
    }
}