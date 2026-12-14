package org.asura.liteflow.flow;

import org.asura.liteflow.domain.OrderContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;

class NotifyComponentTest {

    private NotifyComponent component;

    @BeforeEach
    void setUp() {
        component = spy(new NotifyComponent());
    }

    @Test
    @DisplayName("通知节点只留痕不发真消息：换成短信网关时这里改成 mock 掉 gateway")
    void marksExecuted() {
        OrderContext context = new OrderContext("SO-1", "SKU-1", 1, false, null);
        context.setOriginalAmount(new BigDecimal("100.00"));
        doReturn(context).when(component).getContextBean(OrderContext.class);

        component.process();

        assertThat(context.getExecutedNodes()).containsExactly("notify");
    }
}
