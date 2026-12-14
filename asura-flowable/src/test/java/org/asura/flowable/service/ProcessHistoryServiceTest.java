package org.asura.flowable.service;

import org.asura.flowable.converter.WorkflowViewConverter;
import org.asura.flowable.exception.ProcessInstanceNotFoundException;
import org.asura.flowable.web.dto.ActivityView;
import org.asura.flowable.web.dto.TaskHistoryView;
import org.flowable.engine.HistoryService;
import org.flowable.engine.TaskService;
import org.flowable.engine.history.HistoricActivityInstance;
import org.flowable.engine.history.HistoricActivityInstanceQuery;
import org.flowable.engine.history.HistoricProcessInstance;
import org.flowable.engine.history.HistoricProcessInstanceQuery;
import org.flowable.engine.task.Comment;
import org.flowable.task.api.history.HistoricTaskInstance;
import org.flowable.task.api.history.HistoricTaskInstanceQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Answers.RETURNS_SELF;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/**
 * 历史查询：意见按任务聚合（同一任务多条取最后一条）、实例不存在 404。
 */
class ProcessHistoryServiceTest {

    private HistoryService historyService;
    private TaskService taskService;
    private WorkflowViewConverter converter;
    private ProcessHistoryService service;

    @BeforeEach
    void setUp() {
        historyService = mock(HistoryService.class);
        taskService = mock(TaskService.class);
        converter = mock(WorkflowViewConverter.class);
        service = new ProcessHistoryService(historyService, taskService, converter);
    }

    @Test
    @DisplayName("已办任务：按任务 id 匹配意见，无意见传 null")
    void tasksJoinsComments() {
        stubInstanceExists("pi-1");
        HistoricTaskInstance first = mock(HistoricTaskInstance.class);
        HistoricTaskInstance second = mock(HistoricTaskInstance.class);
        when(first.getId()).thenReturn("t-1");
        when(second.getId()).thenReturn("t-2");
        HistoricTaskInstanceQuery taskQuery = mock(HistoricTaskInstanceQuery.class, withSettings().defaultAnswer(RETURNS_SELF));
        when(historyService.createHistoricTaskInstanceQuery()).thenReturn(taskQuery);
        when(taskQuery.list()).thenReturn(List.of(first, second));
        Comment firstComment = comment("t-1", "第一次意见");
        Comment finalComment = comment("t-1", "最终意见");
        Comment instanceComment = comment(null, "流程级意见");
        when(taskService.getProcessInstanceComments("pi-1"))
                .thenReturn(List.of(firstComment, finalComment, instanceComment));
        TaskHistoryView firstView = mock(TaskHistoryView.class);
        TaskHistoryView secondView = mock(TaskHistoryView.class);
        when(converter.toHistoryView(first, "最终意见")).thenReturn(firstView);
        when(converter.toHistoryView(second, null)).thenReturn(secondView);

        List<TaskHistoryView> views = service.tasks("pi-1");

        assertThat(views).containsExactly(firstView, secondView);
        verify(taskQuery).orderByHistoricTaskInstanceStartTime();
    }

    @Test
    @DisplayName("活动轨迹：按开始时间升序，逐条交给转换器")
    void activities() {
        stubInstanceExists("pi-1");
        HistoricActivityInstance activity = mock(HistoricActivityInstance.class);
        HistoricActivityInstanceQuery activityQuery = mock(HistoricActivityInstanceQuery.class, withSettings().defaultAnswer(RETURNS_SELF));
        when(historyService.createHistoricActivityInstanceQuery()).thenReturn(activityQuery);
        when(activityQuery.list()).thenReturn(List.of(activity));
        ActivityView view = mock(ActivityView.class);
        when(converter.toActivityView(activity)).thenReturn(view);

        assertThat(service.activities("pi-1")).containsExactly(view);
        verify(activityQuery).orderByHistoricActivityInstanceStartTime();
    }

    @Test
    @DisplayName("实例不存在：两个查询都抛 404，且不查意见/任务表")
    void missingInstance() {
        HistoricProcessInstanceQuery query = mock(HistoricProcessInstanceQuery.class, withSettings().defaultAnswer(RETURNS_SELF));
        when(historyService.createHistoricProcessInstanceQuery()).thenReturn(query);
        when(query.singleResult()).thenReturn(null);

        assertThatThrownBy(() -> service.tasks("missing")).isInstanceOf(ProcessInstanceNotFoundException.class);
        assertThatThrownBy(() -> service.activities("missing")).isInstanceOf(ProcessInstanceNotFoundException.class);
        verify(taskService, never()).getProcessInstanceComments(any());
    }

    private void stubInstanceExists(String processInstanceId) {
        HistoricProcessInstanceQuery query = mock(HistoricProcessInstanceQuery.class, withSettings().defaultAnswer(RETURNS_SELF));
        when(historyService.createHistoricProcessInstanceQuery()).thenReturn(query);
        when(query.singleResult()).thenReturn(mock(HistoricProcessInstance.class));
    }

    private static Comment comment(String taskId, String message) {
        Comment comment = mock(Comment.class);
        when(comment.getTaskId()).thenReturn(taskId);
        when(comment.getFullMessage()).thenReturn(message);
        return comment;
    }
}