package org.asura.flowable.service;

import org.asura.flowable.converter.WorkflowViewConverter;
import org.asura.flowable.exception.InvalidRequestException;
import org.asura.flowable.exception.TaskNotFoundException;
import org.asura.flowable.exception.WorkflowException;
import org.asura.flowable.web.dto.CompleteTaskRequest;
import org.asura.flowable.web.dto.PageResult;
import org.asura.flowable.web.dto.TaskQueryRequest;
import org.asura.flowable.web.dto.TaskView;
import org.flowable.common.engine.api.FlowableException;
import org.flowable.common.engine.api.FlowableObjectNotFoundException;
import org.flowable.common.engine.api.FlowableTaskAlreadyClaimedException;
import org.flowable.engine.TaskService;
import org.flowable.task.api.DelegationState;
import org.flowable.task.api.Task;
import org.flowable.task.api.TaskQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 待办任务服务，不启动 Flowable 引擎。
 *
 * <p>这里最要紧的是两处语义：审批动作必须转成 BPMN 网关认的 {@code approved} 布尔变量
 * （写错任务照样完成，只是路由永远走同一分支）；以及"已被别人签走"要报 409 而不是 500。
 */
class WorkflowTaskServiceTest {

    private final TaskService taskService = mock(TaskService.class);
    private final WorkflowViewConverter converter = mock(WorkflowViewConverter.class);
    private final WorkflowTaskService service = new WorkflowTaskService(taskService, converter);

    private TaskQuery query;

    private static Task task(String id, String processInstanceId) {
        Task t = mock(Task.class);
        when(t.getId()).thenReturn(id);
        when(t.getProcessInstanceId()).thenReturn(processInstanceId);
        return t;
    }

    private static TaskView view(String id) {
        return new TaskView(id, "部门审批", "deptApprove", null, "pi-1", "leave",
                "请假流程", "bz-1", "alice", List.of(), List.of("manager"),
                Instant.parse("2026-01-01T00:00:00Z"), null, 50);
    }

    @BeforeEach
    void setUp() {
        query = mock(TaskQuery.class, RETURNS_SELF);
        when(taskService.createTaskQuery()).thenReturn(query);
    }

    @Test
    @DisplayName("分页参数越界在打到引擎之前就拒掉")
    void rejectsInvalidPaging() {
        assertThatThrownBy(() -> service.query(null, 0, 10))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("page");
        assertThatThrownBy(() -> service.query(null, 1, 101))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("size");
        verify(taskService, never()).createTaskQuery();
    }

    @Test
    @DisplayName("所有查询条件都落到 TaskQuery 上，空字段不参与过滤")
    void queryAppliesFilters() {
        when(query.count()).thenReturn(3L);
        Task t = task("t1", "pi-1");
        when(query.listPage(0, 10)).thenReturn(List.of(t));
        when(converter.toView(t)).thenReturn(view("t1"));

        TaskQueryRequest request = new TaskQueryRequest("审批", "deptApprove", "pi-1", "leave",
                "bz-1", "alice", "bob", "manager", true);
        PageResult<TaskView> page = service.query(request, 1, 10);

        verify(query).taskNameLike("%审批%");
        verify(query).taskDefinitionKey("deptApprove");
        verify(query).processInstanceId("pi-1");
        verify(query).processDefinitionKey("leave");
        verify(query).processInstanceBusinessKey("bz-1");
        verify(query).taskAssignee("alice");
        verify(query).taskCandidateUser("bob");
        verify(query).taskCandidateGroup("manager");
        verify(query).taskAssigned();
        verify(query, never()).taskUnassigned();

        assertThat(page.content()).hasSize(1);
        assertThat(page.totalElements()).isEqualTo(3);
        assertThat(page.page()).isEqualTo(1);
        assertThat(page.first()).isTrue();
        // 3 条 / 每页 10 → 只有 1 页，首页即末页
        assertThat(page.last()).isTrue();
    }

    @Test
    @DisplayName("claimed=false 只查未签收")
    void queryUnclaimed() {
        when(query.count()).thenReturn(0L);
        when(query.listPage(anyInt(), anyInt())).thenReturn(List.of());

        service.query(new TaskQueryRequest(null, null, null, null, null, null, null, null, false), 1, 10);

        verify(query).taskUnassigned();
        verify(query, never()).taskAssigned();
    }

    @Test
    @DisplayName("请求为 null 时不加任何过滤，只分页")
    void queryWithoutRequest() {
        when(query.count()).thenReturn(0L);
        when(query.listPage(anyInt(), anyInt())).thenReturn(List.of());

        assertThatCode(() -> service.query(null, 2, 20)).doesNotThrowAnyException();

        verify(query, never()).taskAssignee(anyString());
        assertThat(PageResult.offset(2, 20)).isEqualTo(20);
    }

    @Test
    @DisplayName("任务不存在报 TaskNotFoundException")
    void getMissingTask() {
        when(query.singleResult()).thenReturn(null);

        assertThatThrownBy(() -> service.get("nope"))
                .isInstanceOf(TaskNotFoundException.class)
                .hasMessageContaining("nope");
    }

    @Test
    @DisplayName("流程变量原样透传")
    void getVariablesPassesThrough() {
        Task t = task("t1", "pi-1");
        when(query.singleResult()).thenReturn(t);
        when(taskService.getVariables("t1")).thenReturn(Map.of("days", 3));

        assertThat(service.getVariables("t1")).containsEntry("days", 3);
    }

    @Test
    @DisplayName("签收时 assignee 为空直接 400，不落到引擎")
    void claimRequiresAssignee() {
        assertThatThrownBy(() -> service.claim("t1", " "))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("assignee");
        verify(taskService, never()).claim(anyString(), anyString());
    }

    @Test
    @DisplayName("并发签收冲突翻译成 409 TASK_ALREADY_CLAIMED")
    void claimConflictBecomes409() {
        Task t = task("t1", "pi-1");
        when(query.singleResult()).thenReturn(t);
        org.mockito.Mockito.doThrow(new FlowableTaskAlreadyClaimedException("t1", "bob"))
                .when(taskService).claim("t1", "alice");

        assertThatThrownBy(() -> service.claim("t1", "alice"))
                .isInstanceOf(WorkflowException.class)
                .satisfies(e -> {
                    WorkflowException ex = (WorkflowException) e;
                    assertThat(ex.getCode()).isEqualTo("TASK_ALREADY_CLAIMED");
                    assertThat(ex.getStatus().value()).isEqualTo(409);
                });
    }

    @Test
    @DisplayName("取消签收直接透传")
    void unclaimDelegates() {
        Task t1 = task("t1", "pi-1");
        when(query.singleResult()).thenReturn(t1);

        service.unclaim("t1");

        verify(taskService).unclaim("t1");
    }

    @Test
    @DisplayName("approve 写 approved=true，reject 写 false，并合并调用方变量")
    void completeWritesApprovedVariable() {
        Task t = task("t1", "pi-1");
        when(query.singleResult()).thenReturn(t);
        ArgumentCaptor<Map<String, Object>> vars = ArgumentCaptor.forClass(Map.class);

        service.complete("t1", new CompleteTaskRequest("approve", null, Map.of("days", 3)));
        verify(taskService).complete(eq("t1"), vars.capture());
        assertThat(vars.getValue()).containsEntry("approved", true).containsEntry("days", 3);

        service.complete("t1", new CompleteTaskRequest("REJECT", null, null));
        verify(taskService, org.mockito.Mockito.times(2)).complete(eq("t1"), vars.capture());
        assertThat(vars.getValue()).containsEntry("approved", false);
        // 动作码大小写不敏感，但不会把调用方的变量带进第二次调用
        assertThat(vars.getValue()).doesNotContainKey("days");
    }

    @Test
    @DisplayName("有意见才写 comment，挂在任务所属流程实例上")
    void completeAddsCommentOnlyWhenPresent() {
        Task t1 = task("t1", "pi-1");
        when(query.singleResult()).thenReturn(t1);

        service.complete("t1", new CompleteTaskRequest("approve", "同意", null));

        verify(taskService).addComment("t1", "pi-1", "同意");
    }

    @Test
    @DisplayName("不认识的审批动作报 400，不碰引擎")
    void completeRejectsUnknownAction() {
        Task t1 = task("t1", "pi-1");
        when(query.singleResult()).thenReturn(t1);

        assertThatThrownBy(() -> service.complete("t1", new CompleteTaskRequest("maybe", null, null)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("approve");
        verify(taskService, never()).complete(anyString(), org.mockito.ArgumentMatchers.<Map<String, Object>>any());
    }

    @Test
    @DisplayName("委派的意见前面带“委派:”前缀，便于和历史审批意见区分")
    void delegatePrefixesComment() {
        Task t1 = task("t1", "pi-1");
        when(query.singleResult()).thenReturn(t1);

        service.delegate("t1", "bob", "出差");

        verify(taskService).delegateTask("t1", "bob");
        verify(taskService).addComment("t1", "pi-1", "委派: 出差");
    }

    @Test
    @DisplayName("委派没有意见时不写 comment，assignee 为空直接 400")
    void delegateWithoutComment() {
        Task t1 = task("t1", "pi-1");
        when(query.singleResult()).thenReturn(t1);

        service.delegate("t1", "bob", "  ");
        verify(taskService, never()).addComment(anyString(), anyString(), anyString());

        assertThatThrownBy(() -> service.delegate("t1", "", null))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    @DisplayName("转办直接改 assignee")
    void assignSetsAssignee() {
        Task t1 = task("t1", "pi-1");
        when(query.singleResult()).thenReturn(t1);

        service.assign("t1", "carol");

        verify(taskService).setAssignee("t1", "carol");
    }

    @Test
    @DisplayName("按 id 取任务：存在返回视图，不存在 404")
    void getById() {
        Task existing = task("t-1", "pi-1");
        when(query.singleResult()).thenReturn(existing);
        when(converter.toView(existing)).thenReturn(view("t-1"));

        assertThat(service.get("t-1").taskId()).isEqualTo("t-1");

        when(query.singleResult()).thenReturn(null);
        assertThatThrownBy(() -> service.get("missing")).isInstanceOf(TaskNotFoundException.class);
    }

    @Test
    @DisplayName("取任务变量前先确认任务存在")
    void getVariablesRequiresTask() {
        Task existing = task("t-1", "pi-1");
        when(query.singleResult()).thenReturn(existing);
        when(taskService.getVariables("t-1")).thenReturn(Map.of("approved", true));

        assertThat(service.getVariables("t-1")).containsEntry("approved", true);

        when(query.singleResult()).thenReturn(null);
        assertThatThrownBy(() -> service.getVariables("missing")).isInstanceOf(TaskNotFoundException.class);
    }

    @Test
    @DisplayName("签收 assignee 全是空白同样 400；转办同样")
    void blankAssigneeRejected() {
        assertThatThrownBy(() -> service.claim("t-1", "   ")).isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> service.assign("t-1", "   ")).isInstanceOf(InvalidRequestException.class);
    }

    @Test
    @DisplayName("签收成功：确认任务存在后调用引擎 claim")
    void claimSucceeds() {
        Task existing = task("t-1", "pi-1");
        when(query.singleResult()).thenReturn(existing);

        service.claim("t-1", "alice");

        verify(taskService).claim("t-1", "alice");
    }

    @Test
    @DisplayName("查询条件为 null：不加任何过滤，直接分页")
    void queryWithoutRequestSkipsFilters() {
        when(query.count()).thenReturn(0L);
        when(query.listPage(anyInt(), anyInt())).thenReturn(List.of());

        PageResult<TaskView> result = service.query(null, 1, 20);

        assertThat(result.totalElements()).isZero();
        assertThat(result.content()).isEmpty();
        verify(query, never()).taskNameLike(anyString());
    }

    @Test
    @DisplayName("claimed=true 只查已签收")
    void queryClaimed() {
        when(query.count()).thenReturn(0L);

        service.query(new TaskQueryRequest(null, null, null, null, null, null, null, null, true), 1, 20);

        verify(query).taskAssigned();
    }

    @Test
    @DisplayName("审批时任务已被别人处理：引擎报对象不存在，回 404 而不是 500")
    void completeTaskGoneAfterQueryIs404() {
        Task t = task("t-1", "pi-1");
        when(query.singleResult()).thenReturn(t);
        org.mockito.Mockito.doThrow(new FlowableObjectNotFoundException("task t-1 doesn't exist", Task.class))
                .when(taskService).complete(eq("t-1"), org.mockito.ArgumentMatchers.anyMap());

        assertThatThrownBy(() -> service.complete("t-1", new CompleteTaskRequest("approve", null, null)))
                .isInstanceOf(TaskNotFoundException.class)
                .hasMessageContaining("t-1");
    }

    @Test
    @DisplayName("流程已挂起时审批：翻译成 409 TASK_NOT_OPERABLE")
    void completeSuspendedInstanceIsConflict() {
        Task t = task("t-1", "pi-1");
        when(query.singleResult()).thenReturn(t);
        org.mockito.Mockito.doThrow(new FlowableException("Cannot complete task t-1: process instance is suspended"))
                .when(taskService).complete(eq("t-1"), org.mockito.ArgumentMatchers.anyMap());

        assertThatThrownBy(() -> service.complete("t-1", new CompleteTaskRequest("approve", null, null)))
                .isInstanceOf(WorkflowException.class)
                .satisfies(e -> {
                    WorkflowException ex = (WorkflowException) e;
                    assertThat(ex.getCode()).isEqualTo("TASK_NOT_OPERABLE");
                    assertThat(ex.getStatus().value()).isEqualTo(409);
                });
    }

    @Test
    @DisplayName("签收时任务刚好被删：回 404，不能误报成 409 已被签收")
    void claimTaskGoneAfterQueryIs404() {
        Task t = task("t-1", "pi-1");
        when(query.singleResult()).thenReturn(t);
        org.mockito.Mockito.doThrow(new FlowableObjectNotFoundException("task t-1 doesn't exist", Task.class))
                .when(taskService).claim("t-1", "alice");

        assertThatThrownBy(() -> service.claim("t-1", "alice")).isInstanceOf(TaskNotFoundException.class);
    }

    @Test
    @DisplayName("取消签收/改派时任务已被处理：同样回 404")
    void unclaimAndAssignMissingTaskAre404() {
        Task t = task("t-1", "pi-1");
        when(query.singleResult()).thenReturn(t);
        org.mockito.Mockito.doThrow(new FlowableObjectNotFoundException("task t-1 doesn't exist", Task.class))
                .when(taskService).unclaim("t-1");
        org.mockito.Mockito.doThrow(new FlowableObjectNotFoundException("task t-1 doesn't exist", Task.class))
                .when(taskService).setAssignee("t-1", "bob");

        assertThatThrownBy(() -> service.unclaim("t-1")).isInstanceOf(TaskNotFoundException.class);
        assertThatThrownBy(() -> service.assign("t-1", "bob")).isInstanceOf(TaskNotFoundException.class);
    }

    @Test
    @DisplayName("委派时实例已挂起：409，不回 500")
    void delegateSuspendedIsConflict() {
        Task t = task("t-1", "pi-1");
        when(query.singleResult()).thenReturn(t);
        org.mockito.Mockito.doThrow(new FlowableException("process instance is suspended"))
                .when(taskService).delegateTask("t-1", "bob");

        assertThatThrownBy(() -> service.delegate("t-1", "bob", "我来处理"))
                .isInstanceOf(WorkflowException.class)
                .satisfies(e -> assertThat(((WorkflowException) e).getStatus().value()).isEqualTo(409));
    }

    @Test
    @DisplayName("签收被挂起实例下的任务：409 TASK_NOT_OPERABLE，不能报成「已被签收」")
    void claimSuspendedInstanceIsNotReportedAsAlreadyClaimed() {
        Task t = task("t-1", "pi-1");
        when(query.singleResult()).thenReturn(t);
        org.mockito.Mockito.doThrow(new FlowableException(
                        "Cannot claim task t-1: the task is part of a suspended process instance"))
                .when(taskService).claim("t-1", "alice");

        assertThatThrownBy(() -> service.claim("t-1", "alice"))
                .isInstanceOf(WorkflowException.class)
                .satisfies(e -> {
                    WorkflowException ex = (WorkflowException) e;
                    assertThat(ex.getCode()).isEqualTo("TASK_NOT_OPERABLE");
                    assertThat(ex.getStatus().value()).isEqualTo(409);
                });
    }

    @Test
    @DisplayName("被委派未交回的任务不能直接完成：409 TASK_DELEGATED，不写意见也不碰引擎")
    void completeDelegatedTaskIsConflict() {
        Task t = task("t-1", "pi-1");
        when(t.getDelegationState()).thenReturn(DelegationState.PENDING);
        when(t.getAssignee()).thenReturn("bob");
        when(query.singleResult()).thenReturn(t);

        assertThatThrownBy(() -> service.complete("t-1", new CompleteTaskRequest("approve", "同意", null)))
                .isInstanceOf(WorkflowException.class)
                .satisfies(e -> {
                    WorkflowException ex = (WorkflowException) e;
                    assertThat(ex.getCode()).isEqualTo("TASK_DELEGATED");
                    assertThat(ex.getStatus().value()).isEqualTo(409);
                    assertThat(ex.getMessage()).contains("bob");
                });
        verify(taskService, never()).addComment(anyString(), anyString(), anyString());
        verify(taskService, never()).complete(anyString(), org.mockito.ArgumentMatchers.<Map<String, Object>>any());
    }

    @Test
    @DisplayName("被委派人交回：resolveTask + 带前缀意见")
    void resolveReturnsTaskToOwner() {
        Task t = task("t1", "pi-1");
        when(t.getDelegationState()).thenReturn(DelegationState.PENDING);
        when(query.singleResult()).thenReturn(t);

        service.resolve("t1", "同意");

        verify(taskService).resolveTask("t1");
        verify(taskService).addComment("t1", "pi-1", "委派处理: 同意");
    }

    @Test
    @DisplayName("交回没有意见时不写 comment")
    void resolveWithoutComment() {
        Task t = task("t1", "pi-1");
        when(t.getDelegationState()).thenReturn(DelegationState.PENDING);
        when(query.singleResult()).thenReturn(t);

        service.resolve("t1", null);

        verify(taskService).resolveTask("t1");
        verify(taskService, never()).addComment(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("非委派中的任务不能 resolve：409 TASK_NOT_DELEGATED")
    void resolveNonDelegatedIsConflict() {
        Task t = task("t1", "pi-1");
        when(query.singleResult()).thenReturn(t);

        assertThatThrownBy(() -> service.resolve("t1", null))
                .isInstanceOf(WorkflowException.class)
                .satisfies(e -> assertThat(((WorkflowException) e).getCode()).isEqualTo("TASK_NOT_DELEGATED"));
        verify(taskService, never()).resolveTask(anyString());
    }

    @Test
    @DisplayName("resolve 时任务已被处理：404；实例挂起：409")
    void resolveFailuresTranslated() {
        Task t = task("t-1", "pi-1");
        when(t.getDelegationState()).thenReturn(DelegationState.PENDING);
        when(query.singleResult()).thenReturn(t);
        org.mockito.Mockito.doThrow(new FlowableObjectNotFoundException("task t-1 doesn't exist", Task.class))
                .when(taskService).resolveTask("t-1");
        assertThatThrownBy(() -> service.resolve("t-1", null)).isInstanceOf(TaskNotFoundException.class);

        org.mockito.Mockito.doThrow(new FlowableException("process instance is suspended"))
                .when(taskService).resolveTask("t-1");
        assertThatThrownBy(() -> service.resolve("t-1", null))
                .isInstanceOf(WorkflowException.class)
                .satisfies(e -> assertThat(((WorkflowException) e).getCode()).isEqualTo("TASK_NOT_OPERABLE"));
    }

    @Test
    @DisplayName("请求非空但 claimed=null：两个签收过滤都不加")
    void queryWithNullClaimedSkipsBothFilters() {
        when(query.count()).thenReturn(0L);
        when(query.listPage(anyInt(), anyInt())).thenReturn(List.of());

        service.query(new TaskQueryRequest("审批", null, null, null, null, null, null, null, null), 1, 10);

        verify(query, never()).taskAssigned();
        verify(query, never()).taskUnassigned();
    }
    @Test
    @DisplayName("taskName 里的 % 与 _ 是字面量，不能当通配符（否则搜一个百分号就捞出全部待办）")
    void taskNameWildcardsAreEscaped() {
        when(query.count()).thenReturn(0L);
        when(query.listPage(anyInt(), anyInt())).thenReturn(List.of());

        service.query(new TaskQueryRequest("50%_a\\b", null, null, null, null, null, null, null, null), 1, 10);

        // 期望 SQL 里的模式：%50\%\_a\\b%（先转义反斜杠，再转义 % 和 _）
        verify(query).taskNameLike("%50\\%\\_a\\\\b%");
    }

    @Test
    @DisplayName("签收前把 assignee 首尾空白去掉：\" liu \" 与 \"liu\" 必须是同一个人")
    void claimTrimsAssignee() {
        Task existing = task("t-1", "pi-1");
        when(query.singleResult()).thenReturn(existing);

        service.claim("t-1", "  liu  ");

        verify(taskService).claim("t-1", "liu");
    }

    @Test
    @DisplayName("assignee 超过 255 列宽直接 400，不落到引擎（否则 MySQL Data too long → 500）")
    void claimRejectsOverlongAssignee() {
        assertThatThrownBy(() -> service.claim("t-1", "u".repeat(300)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("255");
        assertThatThrownBy(() -> service.assign("t-1", "u".repeat(300)))
                .isInstanceOf(InvalidRequestException.class);

        verify(taskService, never()).claim(anyString(), anyString());
        verify(taskService, never()).setAssignee(anyString(), anyString());
    }

    @Test
    @DisplayName("assignee 恰好 255 字符是合法上界，原样交给引擎")
    void claimAcceptsAssigneeAtTheColumnWidth() {
        Task existing = task("t-1", "pi-1");
        when(query.singleResult()).thenReturn(existing);
        String exact255 = "u".repeat(255);

        service.claim("t-1", exact255);

        verify(taskService).claim("t-1", exact255);
    }

    @Test
    @DisplayName("委派同样 trim：被委派人标识带空格会让 resolve 后按人查不到任务")
    void delegateTrimsAssignee() {
        Task existing = task("t-1", "pi-1");
        when(query.singleResult()).thenReturn(existing);

        service.delegate("t-1", " bob ", "请帮忙");

        verify(taskService).delegateTask("t-1", "bob");
    }

}
