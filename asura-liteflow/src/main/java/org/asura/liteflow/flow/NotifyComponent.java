package org.asura.liteflow.flow;

import com.yomahub.liteflow.annotation.LiteflowComponent;
import com.yomahub.liteflow.core.NodeComponent;
import org.asura.liteflow.domain.OrderContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 下单成功通知（短信/推送/IM）。与审计日志一起放进 {@code WHEN} 并行执行：
 * 两者互不依赖，串行只会白等一个网络往返。
 * <p>
 * 并行节点里不要共享可变状态，除了上下文里线程安全的收集器（见 {@code OrderContext}）。
 */
@LiteflowComponent(id = "notify", name = "发送通知")
public class NotifyComponent extends NodeComponent {

    private static final Logger log = LoggerFactory.getLogger(NotifyComponent.class);

    @Override
    public void process() {
        OrderContext context = getContextBean(OrderContext.class);
        // 真实实现：调短信/推送网关。失败要不要重试、要不要影响主流程，由业务决定
        log.info("已发送下单成功通知 orderNo={} 应付={}", context.getOrderNo(), context.getPayableAmount());
        context.markExecuted("notify");
    }
}
