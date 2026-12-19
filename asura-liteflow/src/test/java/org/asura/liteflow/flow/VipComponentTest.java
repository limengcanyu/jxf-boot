package org.asura.liteflow.flow;

import org.asura.liteflow.domain.OrderContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;

/**
 * IF 的条件节点：返回值决定走 vipDiscount 还是 coupon 分支。
 */
class VipComponentTest {

    private VipComponent component;

    @BeforeEach
    void setUp() {
        component = spy(new VipComponent());
    }

    private boolean run(boolean vip) {
        OrderContext context = new OrderContext("SO-1", "SKU-1", 1, vip, null);
        doReturn(context).when(component).getContextBean(OrderContext.class);
        boolean result = component.processBoolean();
        // 条件节点也要留痕，否则排查时看不出走了哪个分支
        assertThat(context.getExecutedNodes()).containsExactly("vip");
        return result;
    }

    @Test
    @DisplayName("VIP 用户走真分支")
    void vipIsTrue() {
        assertThat(run(true)).isTrue();
    }

    @Test
    @DisplayName("非 VIP 走假分支（优惠券）")
    void normalUserIsFalse() {
        assertThat(run(false)).isFalse();
    }
}
