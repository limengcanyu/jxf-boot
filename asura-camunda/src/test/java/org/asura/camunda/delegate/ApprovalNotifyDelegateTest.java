package org.asura.camunda.delegate;

import org.camunda.bpm.engine.delegate.BpmnError;
import org.camunda.bpm.engine.delegate.DelegateExecution;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 审批结果通知。
 *
 * <p>下游不可用时必须抛 {@link BpmnError} 交给错误边界兜底，而不是让整个流程实例变成失败态；
 * 反过来，正常情况不能因为 approved 是 null 就炸——未审批也会有通知。
 */
class ApprovalNotifyDelegateTest {

    private final ApprovalNotifyDelegate delegate = new ApprovalNotifyDelegate();

    @Test
    @DisplayName("正常通知不抛异常")
    void normalNotifyPasses() {
        DelegateExecution execution = mock(DelegateExecution.class);
        when(execution.getBusinessKey()).thenReturn("bk-1");
        when(execution.getVariable("approved")).thenReturn(true);

        assertThatCode(() -> delegate.execute(execution)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("审批结果为空也能走完，不空指针")
    void nullApprovedIsTolerated() {
        DelegateExecution execution = mock(DelegateExecution.class);
        when(execution.getBusinessKey()).thenReturn("bk-1");
        when(execution.getVariable("approved")).thenReturn(null);

        assertThatCode(() -> delegate.execute(execution)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("下游失败抛 BpmnError(NOTIFY_FAILED)，交给错误边界而不是卡死流程")
    void notifyFailureThrowsBpmnError() {
        DelegateExecution execution = mock(DelegateExecution.class);
        when(execution.getBusinessKey()).thenReturn("bk-1");
        when(execution.getVariable("approved")).thenReturn(true);
        when(execution.getVariable("notifyFail")).thenReturn(true);

        assertThatThrownBy(() -> delegate.execute(execution))
                .isInstanceOf(BpmnError.class)
                .extracting(e -> ((BpmnError) e).getErrorCode())
                .isEqualTo("NOTIFY_FAILED");
    }
}