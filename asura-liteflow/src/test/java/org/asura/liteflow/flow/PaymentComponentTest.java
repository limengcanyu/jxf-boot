package org.asura.liteflow.flow;

import org.asura.liteflow.config.PaymentProperties;
import org.asura.liteflow.domain.OrderContext;
import org.asura.liteflow.exception.PaymentRejectedException;
import org.asura.liteflow.service.PaymentGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;

class PaymentComponentTest {

    private PaymentComponent component;

    @BeforeEach
    void setUp() {
        component = spy(new PaymentComponent(
                new PaymentGateway(new PaymentProperties(new BigDecimal("5000")))));
    }

    private OrderContext contextWith(String payable) {
        OrderContext context = new OrderContext("SO-1", "SKU-1", 1, false, null);
        context.setOriginalAmount(new BigDecimal(payable));
        doReturn(context).when(component).getContextBean(OrderContext.class);
        return context;
    }

    @Test
    @DisplayName("支付成功才留痕：audit/notify 据此判断这单真的付过款")
    void successMarksExecuted() {
        OrderContext context = contextWith("4999.00");

        component.process();

        assertThat(context.getExecutedNodes()).containsExactly("payment");
        // 不可逆点：之后任何节点失败都不许回滚库存
        assertThat(context.isPaid()).isTrue();
    }

    @Test
    @DisplayName("超限拒付时异常向上抛，让 LiteFlow 触发库存回滚，且不留 payment 痕迹")
    void rejectedPropagates() {
        OrderContext context = contextWith("5000.01");

        assertThatThrownBy(() -> component.process())
                .isInstanceOf(PaymentRejectedException.class);
        assertThat(context.getExecutedNodes()).isEmpty();
        // 没收到钱，库存必须允许回滚
        assertThat(context.isPaid()).isFalse();
    }
}
