package org.asura.liteflow.flow;

import org.asura.liteflow.domain.OrderContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;

class AuditComponentTest {

    private AuditComponent component;

    @BeforeEach
    void setUp() {
        component = spy(new AuditComponent());
    }

    @Test
    @DisplayName("审计节点留痕，且不改变应付金额")
    void marksExecutedWithoutTouchingAmount() {
        OrderContext context = new OrderContext("SO-1", "SKU-1", 1, false, null);
        context.setOriginalAmount(new BigDecimal("100.00"));
        doReturn(context).when(component).getContextBean(OrderContext.class);

        component.process();

        assertThat(context.getExecutedNodes()).containsExactly("audit");
        assertThat(context.getPayableAmount()).isEqualByComparingTo("100.00");
    }
}
