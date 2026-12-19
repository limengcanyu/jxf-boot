package org.asura.camunda.delegate;

import org.camunda.bpm.engine.delegate.DelegateExecution;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** 超时升级：只在流程变量上打 escalated 标记，供审计按标记捞出所有超时单。 */
class TimeoutEscalationDelegateTest {

    private final TimeoutEscalationDelegate delegate = new TimeoutEscalationDelegate();

    @Test
    void marksInstanceAsEscalated() {
        DelegateExecution execution = mock(DelegateExecution.class);

        delegate.execute(execution);

        verify(execution).setVariable("escalated", true);
    }
}