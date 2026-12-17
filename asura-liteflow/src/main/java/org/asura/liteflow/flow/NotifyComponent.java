package org.asura.liteflow.flow;

import com.yomahub.liteflow.annotation.LiteflowComponent;
import com.yomahub.liteflow.core.NodeComponent;
import org.asura.liteflow.domain.OrderContext;
import org.asura.liteflow.service.NotificationGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 下单成功通知（短信/推送/IM）。与审计日志一起放进 {@code WHEN} 并行执行：
 * 两者互不依赖，串行只会白等一个网络往返。
 * <p>
 * <b>它是"旁路节点"：必须自己吞掉异常。</b>它跑在支付成功之后，如果让异常冒泡，LiteFlow 会把整条链判为失败
 * 并逆序回滚已执行节点——库存被还回去，钱却已经收了。所以这里只记 {@code bypassFailures}，
 * 由上层（对账/重试任务）补发；{@code StockComponent.rollback()} 里还有第二道闸（已支付不回滚）。
 */
@LiteflowComponent(id = "notify", name = "发送通知")
public class NotifyComponent extends NodeComponent {

    private static final Logger log = LoggerFactory.getLogger(NotifyComponent.class);

    private final NotificationGateway notificationGateway;

    public NotifyComponent(NotificationGateway notificationGateway) {
        this.notificationGateway = notificationGateway;
    }

    @Override
    public void process() {
        OrderContext context = getContextBean(OrderContext.class);
        try {
            notificationGateway.send(context.getOrderNo(), context.getPayableAmount());
        } catch (RuntimeException ex) {
            // 旁路失败不是下单失败：钱已收、库存已扣，订单成立
            context.markBypassFailed("notify");
            log.error("通知发送失败，已记录待补发 orderNo={} 原因={}", context.getOrderNo(), ex.getMessage());
        }
        context.markExecuted("notify");
    }
}