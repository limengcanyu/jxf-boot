package org.asura.liteflow.flow;

import com.yomahub.liteflow.annotation.LiteflowComponent;
import com.yomahub.liteflow.core.NodeBooleanComponent;
import org.asura.liteflow.domain.OrderContext;

/**
 * IF 的条件节点：必须是 {@link NodeBooleanComponent}，只回答"是不是"。
 * 条件节点里不要改业务数据——它只负责分流。
 */
@LiteflowComponent(id = "vip", name = "是否 VIP")
public class VipComponent extends NodeBooleanComponent {

    @Override
    public boolean processBoolean() {
        OrderContext context = getContextBean(OrderContext.class);
        context.markExecuted("vip");
        return context.isVip();
    }
}
