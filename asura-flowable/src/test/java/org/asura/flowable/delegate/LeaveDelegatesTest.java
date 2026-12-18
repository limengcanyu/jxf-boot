package org.asura.flowable.delegate;

import org.flowable.engine.delegate.DelegateExecution;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 两个 BPMN 回调：结束监听器只读不写，归档 delegate 要回写 archived=true。
 */
class LeaveDelegatesTest {

    @Test
    @DisplayName("结束监听器：读取 approved 与 businessKey，不修改流程")
    void resultListenerReadsOnly() {
        DelegateExecution execution = mock(DelegateExecution.class);
        when(execution.getVariable("approved")).thenReturn(true);
        when(execution.getProcessInstanceBusinessKey()).thenReturn("BK-1");
        when(execution.getCurrentActivityId()).thenReturn("end-approved");

        new LeaveResultListener().notify(execution);

        verify(execution).getVariable("approved");
        verify(execution).getProcessInstanceBusinessKey();
        verify(execution).getCurrentActivityId();
    }

    @Test
    @DisplayName("归档 delegate：写 archived=true")
    void archiveDelegateWritesFlag() {
        DelegateExecution execution = mock(DelegateExecution.class);
        when(execution.getVariable("applicant")).thenReturn("alice");
        when(execution.getProcessInstanceBusinessKey()).thenReturn("BK-1");
        when(execution.getProcessInstanceId()).thenReturn("pi-1");

        new LeaveArchiveDelegate().execute(execution);

        verify(execution).setVariable("archived", true);
    }

    @Test
    @DisplayName("归档 delegate：applicant 不是字符串（比如数字）也不抛 ClassCastException")
    void archiveDelegateAcceptsNonStringApplicant() {
        DelegateExecution execution = mock(DelegateExecution.class);
        when(execution.getVariable("applicant")).thenReturn(1001);
        when(execution.getProcessInstanceBusinessKey()).thenReturn("BK-2");
        when(execution.getProcessInstanceId()).thenReturn("pi-2");

        new LeaveArchiveDelegate().execute(execution);

        verify(execution).setVariable("archived", true);
    }

    @Test
    @DisplayName("归档 delegate：applicant 缺失也不炸")
    void archiveDelegateToleratesMissingApplicant() {
        DelegateExecution execution = mock(DelegateExecution.class);
        when(execution.getProcessInstanceBusinessKey()).thenReturn("BK-3");
        when(execution.getProcessInstanceId()).thenReturn("pi-3");

        new LeaveArchiveDelegate().execute(execution);

        verify(execution).setVariable("archived", true);
    }
}
