package org.asura.camunda.listener;

import org.asura.camunda.domain.LeaveRequestService;
import org.camunda.bpm.engine.delegate.DelegateExecution;
import org.camunda.bpm.engine.delegate.ExecutionListener;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 流程结束回调业务状态。
 *
 * <p>这个监听器挂在多个节点上，必须按事件名过滤：只有 end 才改业务状态，
 * 否则流程走到中间节点就把单据置成终态了。
 */
class LeaveStatusListenerTest {

    private final LeaveRequestService service = mock(LeaveRequestService.class);
    private final LeaveStatusListener listener = new LeaveStatusListener(service);

    @Test
    @DisplayName("非 end 事件一律不回调")
    void ignoresNonEndEvents() {
        DelegateExecution execution = mock(DelegateExecution.class);
        when(execution.getEventName()).thenReturn(ExecutionListener.EVENTNAME_START);

        listener.notify(execution);

        verify(service, never()).finish(org.mockito.ArgumentMatchers.anyString(), anyBoolean());
    }

    @Test
    @DisplayName("end + approved=true → finish(businessKey, true)")
    void endWithApprovalFinishesTrue() {
        DelegateExecution execution = mock(DelegateExecution.class);
        when(execution.getEventName()).thenReturn(ExecutionListener.EVENTNAME_END);
        when(execution.getBusinessKey()).thenReturn("bk-1");
        when(execution.getVariable("approved")).thenReturn(true);

        listener.notify(execution);

        verify(service).finish("bk-1", true);
    }

    @Test
    @DisplayName("end 但 approved 缺失 → 按拒绝处理，不能因为 null 卡住")
    void endWithoutVariableFinishesFalse() {
        DelegateExecution execution = mock(DelegateExecution.class);
        when(execution.getEventName()).thenReturn(ExecutionListener.EVENTNAME_END);
        when(execution.getBusinessKey()).thenReturn("bk-1");
        when(execution.getVariable("approved")).thenReturn(null);

        listener.notify(execution);

        verify(service).finish(eq("bk-1"), eq(false));
    }
}