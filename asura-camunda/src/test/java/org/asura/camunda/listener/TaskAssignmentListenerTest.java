package org.asura.camunda.listener;

import org.camunda.bpm.engine.delegate.DelegateTask;
import org.camunda.bpm.engine.delegate.TaskListener;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 任务创建时的统一加工：到期时间、优先级、本地时间戳。
 *
 * <p>两个"已设置就不覆盖"的判断是重点：BPMN 建模时如果显式给了 dueDate 或 priority，
 * 监听器不能把它盖掉，否则模型里的配置形同虚设。
 */
class TaskAssignmentListenerTest {

    private final TaskAssignmentListener listener = new TaskAssignmentListener();

    @Test
    @DisplayName("非 create 事件直接返回")
    void ignoresNonCreateEvents() {
        DelegateTask task = mock(DelegateTask.class);
        when(task.getEventName()).thenReturn(TaskListener.EVENTNAME_COMPLETE);

        listener.notify(task);

        verify(task, never()).setDueDate(any(Date.class));
        verify(task, never()).setPriority(org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    @DisplayName("到期时间为空时补默认两天")
    void setsDefaultDueDateWhenMissing() {
        DelegateTask task = mock(DelegateTask.class);
        when(task.getEventName()).thenReturn(TaskListener.EVENTNAME_CREATE);
        when(task.getDueDate()).thenReturn(null);

        listener.notify(task);

        verify(task).setDueDate(any(Date.class));
    }

    @Test
    @DisplayName("已经给了到期时间就不动它")
    void keepsExistingDueDate() {
        DelegateTask task = mock(DelegateTask.class);
        Date given = new Date(1_700_000_000_000L);
        when(task.getEventName()).thenReturn(TaskListener.EVENTNAME_CREATE);
        when(task.getDueDate()).thenReturn(given);

        listener.notify(task);

        verify(task, never()).setDueDate(any(Date.class));
    }

    @Test
    @DisplayName("优先级为 0（未设置）时补 50，已设置则保留")
    void fillsPriorityOnlyWhenUnset() {
        DelegateTask unset = mock(DelegateTask.class);
        when(unset.getEventName()).thenReturn(TaskListener.EVENTNAME_CREATE);
        when(unset.getPriority()).thenReturn(0);
        listener.notify(unset);
        verify(unset).setPriority(50);

        DelegateTask given = mock(DelegateTask.class);
        when(given.getEventName()).thenReturn(TaskListener.EVENTNAME_CREATE);
        when(given.getPriority()).thenReturn(80);
        listener.notify(given);
        verify(given, never()).setPriority(org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    @DisplayName("总是写一条 assignedAt 本地变量，值是 ISO 时间")
    void alwaysRecordsAssignedAt() {
        DelegateTask task = mock(DelegateTask.class);
        when(task.getEventName()).thenReturn(TaskListener.EVENTNAME_CREATE);

        listener.notify(task);

        var captor = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(task).setVariableLocal(eq("assignedAt"), captor.capture());
        assertThat(captor.getValue()).matches("\\d{4}-\\d{2}-\\d{2}T.*");
    }
}