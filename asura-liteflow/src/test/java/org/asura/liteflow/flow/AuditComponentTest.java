package org.asura.liteflow.flow;

import org.asura.liteflow.domain.OrderContext;
import org.asura.liteflow.service.AuditRecorder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

class AuditComponentTest {

    private AuditRecorder auditRecorder;
    private AuditComponent component;

    @BeforeEach
    void setUp() {
        auditRecorder = mock(AuditRecorder.class);
        component = spy(new AuditComponent(auditRecorder));
    }

    @Test
    @DisplayName("审计节点留痕，且不改变应付金额")
    void marksExecutedWithoutTouchingAmount() {
        OrderContext context = new OrderContext("SO-1", "SKU-1", 1, false, null);
        context.setOriginalAmount(new BigDecimal("100.00"));
        doReturn(context).when(component).getContextBean(OrderContext.class);

        component.process();

        assertThat(context.getExecutedNodes()).containsExactly("audit");
        assertThat(context.getBypassFailures()).isEmpty();
        assertThat(context.getPayableAmount()).isEqualByComparingTo("100.00");
        verify(auditRecorder).record(context);
    }

    @Test
    @DisplayName("审计写不进去也只记失败，不许把异常抛给引擎——钱已收、库存已扣，链不能翻成失败")
    void auditFailureIsDegraded() {
        OrderContext context = new OrderContext("SO-1", "SKU-1", 1, false, null);
        doReturn(context).when(component).getContextBean(OrderContext.class);
        doThrow(new IllegalStateException("审计表不可写")).when(auditRecorder).record(context);

        assertThatCode(component::process).doesNotThrowAnyException();

        assertThat(context.getBypassFailures()).containsExactly("audit");
        assertThat(context.getExecutedNodes()).containsExactly("audit");
    }
}
