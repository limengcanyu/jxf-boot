package org.asura.camunda.delegate;

import org.camunda.bpm.engine.delegate.BpmnError;
import org.camunda.bpm.engine.delegate.DelegateExecution;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 订单校验委托。
 *
 * <p>抛 {@link BpmnError} 而不是普通异常是刻意的：BpmnError 会被流程的错误边界事件接住、
 * 正常结束实例；普通异常只会让实例挂在失败状态等人清。校验不通过必须走前者。
 */
class OrderValidateDelegateTest {

    private final OrderValidateDelegate delegate = new OrderValidateDelegate();

    @Test
    @DisplayName("订单号存在：打上 validated 标记，流程继续")
    void validOrderSetsFlag() {
        DelegateExecution execution = mock(DelegateExecution.class);
        when(execution.getVariable("orderId")).thenReturn("o-1");

        delegate.execute(execution);

        verify(execution).setVariable("validated", true);
    }

    @Test
    @DisplayName("订单号缺失：抛 BpmnError(INVALID_ORDER)，不是空指针")
    void missingOrderThrowsBpmnError() {
        DelegateExecution execution = mock(DelegateExecution.class);
        when(execution.getVariable("orderId")).thenReturn(null);

        assertThatThrownBy(() -> delegate.execute(execution))
                .isInstanceOf(BpmnError.class)
                .hasMessageContaining("订单号缺失")
                .extracting(e -> ((BpmnError) e).getErrorCode())
                .isEqualTo("INVALID_ORDER");
    }

    @Test
    @DisplayName("订单号是空白串也拦住")
    void blankOrderThrows() {
        DelegateExecution execution = mock(DelegateExecution.class);
        when(execution.getVariable("orderId")).thenReturn("   ");

        assertThatThrownBy(() -> delegate.execute(execution)).isInstanceOf(BpmnError.class);
    }

    @Test
    @DisplayName("订单号是数字也算有效，String.valueOf 能收下")
    void numericOrderIsAccepted() {
        DelegateExecution execution = mock(DelegateExecution.class);
        when(execution.getVariable("orderId")).thenReturn(10086);

        assertThatCode(() -> delegate.execute(execution)).doesNotThrowAnyException();
    }
}