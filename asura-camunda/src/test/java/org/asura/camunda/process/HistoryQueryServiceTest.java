package org.asura.camunda.process;

import org.asura.camunda.ErrorCode;
import org.asura.camunda.dto.ActivityView;
import org.asura.camunda.dto.HistoricTaskView;
import org.asura.camunda.exception.BizException;
import org.camunda.bpm.engine.HistoryService;
import org.camunda.bpm.engine.history.HistoricActivityInstance;
import org.camunda.bpm.engine.history.HistoricActivityInstanceQuery;
import org.camunda.bpm.engine.history.HistoricProcessInstance;
import org.camunda.bpm.engine.history.HistoricProcessInstanceQuery;
import org.camunda.bpm.engine.history.HistoricTaskInstance;
import org.camunda.bpm.engine.history.HistoricTaskInstanceQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/**
 * 历史查询：活动轨迹、任务历史、平均办结时长（空样本 / 有 null 时长）。
 */
class HistoryQueryServiceTest {

    private HistoryService historyService;
    private HistoryQueryService service;
    private HistoricProcessInstanceQuery instanceQuery;

    @BeforeEach
    void setUp() {
        historyService = mock(HistoryService.class);
        instanceQuery = mock(HistoricProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(historyService.createHistoricProcessInstanceQuery()).thenReturn(instanceQuery);
        service = new HistoryQueryService(historyService);
    }

    @Test
    @DisplayName("活动轨迹：按开始时间升序返回，时间与取消标记原样映射")
    void activities() {
        HistoricProcessInstance ready = historic();
        when(instanceQuery.singleResult()).thenReturn(ready);
        HistoricActivityInstanceQuery query = mock(HistoricActivityInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(historyService.createHistoricActivityInstanceQuery()).thenReturn(query);
        HistoricActivityInstance activity = mock(HistoricActivityInstance.class);
        when(activity.getActivityId()).thenReturn("manager-approve");
        when(activity.getActivityName()).thenReturn("经理审批");
        when(activity.getActivityType()).thenReturn("userTask");
        when(activity.getAssignee()).thenReturn("alice");
        when(activity.getStartTime()).thenReturn(Date.from(Instant.parse("2026-01-01T00:00:00Z")));
        when(activity.getEndTime()).thenReturn(Date.from(Instant.parse("2026-01-01T00:01:00Z")));
        when(activity.getDurationInMillis()).thenReturn(60_000L);
        when(activity.isCanceled()).thenReturn(false);
        when(query.list()).thenReturn(List.of(activity));

        List<ActivityView> views = service.activities("pi-1");

        assertThat(views).hasSize(1);
        assertThat(views.getFirst().activityId()).isEqualTo("manager-approve");
        assertThat(views.getFirst().durationInMillis()).isEqualTo(60_000L);
    }

    @Test
    @DisplayName("活动轨迹：实例不存在 404，且不查活动表")
    void activitiesRequireInstance() {
        when(instanceQuery.singleResult()).thenReturn(null);

        assertThatThrownBy(() -> service.activities("missing"))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode()).isEqualTo(ErrorCode.INSTANCE_NOT_FOUND));
    }

    @Test
    @DisplayName("任务历史：完成时间、删除原因原样映射")
    void tasks() {
        HistoricProcessInstance ready = historic();
        when(instanceQuery.singleResult()).thenReturn(ready);
        HistoricTaskInstanceQuery query = mock(HistoricTaskInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(historyService.createHistoricTaskInstanceQuery()).thenReturn(query);
        HistoricTaskInstance task = mock(HistoricTaskInstance.class);
        when(task.getId()).thenReturn("t-1");
        when(task.getTaskDefinitionKey()).thenReturn("manager-approve");
        when(task.getName()).thenReturn("经理审批");
        when(task.getAssignee()).thenReturn("alice");
        when(task.getStartTime()).thenReturn(Date.from(Instant.parse("2026-01-01T00:00:00Z")));
        when(task.getDurationInMillis()).thenReturn(30_000L);
        when(query.list()).thenReturn(List.of(task));

        List<HistoricTaskView> views = service.tasks("pi-1");

        assertThat(views.getFirst().id()).isEqualTo("t-1");
        assertThat(views.getFirst().endTime()).isNull();
        assertThat(views.getFirst().deleteReason()).isNull();
    }

    @Test
    @DisplayName("任务历史：实例不存在 404")
    void tasksRequireInstance() {
        when(instanceQuery.singleResult()).thenReturn(null);
        assertThatThrownBy(() -> service.tasks("missing")).isInstanceOf(BizException.class);
    }

    @Test
    @DisplayName("活动轨迹：还没结束的活动没有结束时间，不能抛 NPE")
    void activitiesWithoutTimes() {
        HistoricProcessInstance finished = historic();
        when(instanceQuery.singleResult()).thenReturn(finished);
        HistoricActivityInstanceQuery query = mock(HistoricActivityInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(historyService.createHistoricActivityInstanceQuery()).thenReturn(query);
        HistoricActivityInstance running = mock(HistoricActivityInstance.class);
        when(running.getActivityId()).thenReturn("director-approve");
        when(query.list()).thenReturn(List.of(running));

        ActivityView view = service.activities("pi-1").getFirst();

        assertThat(view.startTime()).isNull();
        assertThat(view.endTime()).isNull();
    }

    @Test
    @DisplayName("任务历史：进行中的任务没有结束时间与删除原因")
    void tasksWithoutTimes() {
        HistoricProcessInstance finished = historic();
        when(instanceQuery.singleResult()).thenReturn(finished);
        HistoricTaskInstanceQuery query = mock(HistoricTaskInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(historyService.createHistoricTaskInstanceQuery()).thenReturn(query);
        HistoricTaskInstance running = mock(HistoricTaskInstance.class);
        when(running.getId()).thenReturn("t-2");
        when(query.list()).thenReturn(List.of(running));

        HistoricTaskView view = service.tasks("pi-1").getFirst();

        assertThat(view.startTime()).isNull();
        assertThat(view.endTime()).isNull();
    }

    @Test
    @DisplayName("任务历史：已完成任务带结束时间")
    void tasksWithEndTime() {
        HistoricProcessInstance finished = historic();
        when(instanceQuery.singleResult()).thenReturn(finished);
        HistoricTaskInstanceQuery query = mock(HistoricTaskInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(historyService.createHistoricTaskInstanceQuery()).thenReturn(query);
        HistoricTaskInstance done = mock(HistoricTaskInstance.class);
        when(done.getId()).thenReturn("t-3");
        when(done.getStartTime()).thenReturn(Date.from(Instant.parse("2026-01-01T00:00:00Z")));
        when(done.getEndTime()).thenReturn(Date.from(Instant.parse("2026-01-01T00:05:00Z")));
        when(query.list()).thenReturn(List.of(done));

        HistoricTaskView view = service.tasks("pi-1").getFirst();

        assertThat(view.endTime()).isEqualTo(Instant.parse("2026-01-01T00:05:00Z"));
    }

    @Test
    @DisplayName("平均时长：空样本返回 0")
    void averageDurationEmpty() {
        when(instanceQuery.listPage(0, 10)).thenReturn(List.of());
        assertThat(service.averageDurationMillis("leaveApproval", 10)).isZero();
    }

    @Test
    @DisplayName("平均时长：跳过 null 时长，只按有效样本平均")
    void averageDurationSkipsNull() {
        HistoricProcessInstance a = historic(60_000L);
        HistoricProcessInstance b = historic(null);
        HistoricProcessInstance c = historic(120_000L);
        when(instanceQuery.listPage(0, 10)).thenReturn(List.of(a, b, c));

        assertThat(service.averageDurationMillis("leaveApproval", 10)).isEqualTo(90_000d);
        assertThat(service.averageDurationSeconds("leaveApproval", 10)).isEqualTo(90);
    }

    @Test
    @DisplayName("平均时长：全部为 null 时返回 0，不做除零")
    void averageDurationAllNull() {
        HistoricProcessInstance first = historic(null);
        HistoricProcessInstance second = historic(null);
        when(instanceQuery.listPage(0, 10)).thenReturn(List.of(first, second));
        assertThat(service.averageDurationMillis("leaveApproval", 10)).isZero();
    }

    private static HistoricProcessInstance historic() {
        return historic(60_000L);
    }

    private static HistoricProcessInstance historic(Long duration) {
        HistoricProcessInstance instance = mock(HistoricProcessInstance.class);
        when(instance.getId()).thenReturn("pi-1");
        when(instance.getDurationInMillis()).thenReturn(duration);
        return instance;
    }
}