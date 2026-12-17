package org.asura.liteflow.flow;

import org.asura.liteflow.domain.OrderContext;
import org.asura.liteflow.service.NotificationGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;

class NotifyComponentTest {

    private NotificationGateway gateway;
    private NotifyComponent component;

    @BeforeEach
    void setUp() {
        gateway = mock(NotificationGateway.class);
        component = spy(new NotifyComponent(gateway));
    }

    private OrderContext context() {
        OrderContext context = new OrderContext("SO-1", "SKU-1", 1, false, null);
        context.setOriginalAmount(new BigDecimal("100.00"));
        doReturn(context).when(component).getContextBean(OrderContext.class);
        return context;
    }

    @Test
    @DisplayName("网关正常：只留痕，不记降级")
    void marksExecuted() {
        OrderContext context = context();

        component.process();

        assertThat(context.getExecutedNodes()).containsExactly("notify");
        assertThat(context.getBypassFailures()).isEmpty();
    }

    @Test
    @DisplayName("网关挂了：异常必须被吞掉，只记 bypassFailures——钱已收了，不能把整条链判失败")
    void swallowsGatewayFailure() {
        OrderContext context = context();
        doThrow(new IllegalStateException("网关超时")).when(gateway).send(any(), any());

        assertThatCode(component::process).doesNotThrowAnyException();

        assertThat(context.getBypassFailures()).containsExactly("notify");
        assertThat(context.getExecutedNodes()).containsExactly("notify");
    }
}