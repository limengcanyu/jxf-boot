package org.asura.liteflow.flow;

import com.yomahub.liteflow.annotation.LiteflowComponent;
import com.yomahub.liteflow.core.NodeComponent;
import org.asura.liteflow.domain.OrderContext;
import org.asura.liteflow.service.PaymentGateway;

/**
 * 支付节点。放在扣库存之后：一旦支付失败，库存节点的 rollback 会被触发。
 */
@LiteflowComponent(id = "payment", name = "支付")
public class PaymentComponent extends NodeComponent {

    private final PaymentGateway paymentGateway;

    public PaymentComponent(PaymentGateway paymentGateway) {
        this.paymentGateway = paymentGateway;
    }

    @Override
    public void process() {
        OrderContext context = getContextBean(OrderContext.class);
        paymentGateway.pay(context.getOrderNo(), context.getPayableAmount());
        // 收款成功是整条链的"不可逆点"：之后的节点再失败也不能把库存还回去（钱已经收了）
        context.markPaid();
        context.markExecuted("payment");
    }
}
