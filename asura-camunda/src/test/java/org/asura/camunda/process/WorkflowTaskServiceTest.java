package org.asura.camunda.process;

import org.asura.camunda.ErrorCode;
import org.asura.camunda.dto.CompleteTaskRequest;
import org.asura.camunda.dto.PageResult;
import org.asura.camunda.dto.TaskView;
import org.asura.camunda.exception.BizException;
import org.camunda.bpm.engine.IdentityService;
import org.camunda.bpm.engine.RepositoryService;
import org.camunda.bpm.engine.RuntimeService;
import org.camunda.bpm.engine.TaskService;
import org.camunda.bpm.engine.repository.ProcessDefinition;
import org.camunda.bpm.engine.repository.ProcessDefinitionQuery;
import org.camunda.bpm.engine.runtime.ProcessInstance;
import org.camunda.bpm.engine.runtime.ProcessInstanceQuery;
import org.camunda.bpm.engine.task.IdentityLink;
import org.camunda.bpm.engine.task.Task;
import org.camunda.bpm.engine.task.TaskQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.camunda.bpm.engine.impl.identity.Authentication;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/**
 * 待办任务服务：查询过滤与 businessKey 批量补齐、签收冲突、委派回办、完成时写评论。
 */
class WorkflowTaskServiceTest {

    private TaskService taskService;
    private RuntimeService runtimeService;
    private IdentityService identityService;
    private RepositoryService repositoryService;
    private WorkflowTaskService service;

    @BeforeEach
    void setUp() {
        taskService = mock(TaskService.class);
        runtimeService = mock(RuntimeService.class);
        identityService = mock(IdentityService.class);
        repositoryService = mock(RepositoryService.class);
        service = new WorkflowTaskService(taskService, runtimeService, identityService, repositoryService);
    }

    @Test
    @DisplayName("分页：五个过滤条件都下推，businessKey 批量查出来，候选组去重且只认 candidate")
    void pageAppliesFiltersAndResolvesBusinessKey() {
        TaskQuery query = mock(TaskQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        Task task = task("t-1", "pi-1");
        when(taskService.createTaskQuery()).thenReturn(query);
        when(query.count()).thenReturn(1L);
        when(query.listPage(0, 20)).thenReturn(List.of(task));
        IdentityLink candidate = link("candidate", "managers");
        IdentityLink duplicate = link("candidate", "managers");
        IdentityLink noGroup = link("candidate", null);
        IdentityLink assigneeLink = link("assignee", "hr");
        IdentityLink director = link("candidate", "directors");
        when(taskService.getIdentityLinksForTask("t-1"))
                .thenReturn(List.of(candidate, duplicate, noGroup, assigneeLink, director));

        ProcessInstanceQuery instanceQuery = mock(ProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        ProcessInstance instance = mock(ProcessInstance.class);
        when(instance.getId()).thenReturn("pi-1");
        when(instance.getBusinessKey()).thenReturn("BK-1");
        when(runtimeService.createProcessInstanceQuery()).thenReturn(instanceQuery);
        when(instanceQuery.list()).thenReturn(List.of(instance));
        ProcessDefinitionQuery definitionQuery = mock(ProcessDefinitionQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        ProcessDefinition definition = mock(ProcessDefinition.class);
        when(definition.getId()).thenReturn("leaveApproval:1:1");
        when(definition.getKey()).thenReturn("leaveApproval");
        when(repositoryService.createProcessDefinitionQuery()).thenReturn(definitionQuery);
        when(definitionQuery.list()).thenReturn(List.of(definition));

        PageResult<TaskView> result = service.page("alice", "bob", "managers", "leaveApproval", "pi-1", 1, 20);

        TaskView view = result.items().getFirst();
        // 任务对象上只有定义 id，视图必须给出真正的 key，而不是 "leaveApproval:1:1"
        assertThat(view.processDefinitionKey()).isEqualTo("leaveApproval");
        assertThat(view.candidateGroups()).containsExactly("managers", "directors");
        assertThat(view.businessKey()).isEqualTo("BK-1");
        assertThat(view.createTime()).isEqualTo(Instant.parse("2026-01-01T00:00:00Z"));
        verify(query).taskAssignee("alice");
        verify(query).taskCandidateUser("bob");
        verify(query).taskCandidateGroup("managers");
        verify(query).processDefinitionKey("leaveApproval");
        verify(query).processInstanceId("pi-1");
    }

    @Test
    @DisplayName("分页：过滤条件全空、任务也没有实例 id 时不查运行实例")
    void pageWithoutFiltersOrInstances() {
        TaskQuery query = mock(TaskQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        Task task = task("t-2", null);
        when(task.getProcessDefinitionId()).thenReturn(null);
        when(taskService.createTaskQuery()).thenReturn(query);
        when(query.count()).thenReturn(1L);
        when(query.listPage(0, 10)).thenReturn(List.of(task));
        when(taskService.getIdentityLinksForTask("t-2")).thenReturn(List.of());

        PageResult<TaskView> result = service.page(null, " ", null, "", null, 1, 10);

        assertThat(result.items().getFirst().businessKey()).isNull();
        assertThat(result.items().getFirst().processDefinitionKey()).isNull();
        verify(query, never()).taskAssignee(anyString());
        verify(runtimeService, never()).createProcessInstanceQuery();
        verify(repositoryService, never()).createProcessDefinitionQuery();
    }

    @Test
    @DisplayName("变量：任务必须存在")
    void variablesRequireTask() {
        stubTaskQuery(task("t-3", "pi-3"));
        when(taskService.getVariables("t-3")).thenReturn(Map.of("approved", true));
        assertThat(service.variables("t-3")).containsEntry("approved", true);

        stubTaskQuery((Task) null);
        assertThatThrownBy(() -> service.variables("missing"))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode()).isEqualTo(ErrorCode.TASK_NOT_FOUND));
    }

    @Test
    @DisplayName("签收：已被别人签收时 409，不覆盖")
    void claimRejectsOtherAssignee() {
        stubTaskQuery(taskWithAssignee("t-4", "pi-4", "bob"));

        assertThatThrownBy(() -> service.claim("t-4", "alice"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("任务已被 bob 签收")
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode()).isEqualTo(ErrorCode.TASK_STATE_CONFLICT));
        verify(taskService, never()).claim(anyString(), anyString());
    }

    @Test
    @DisplayName("签收：未签收或已签给自己时可以签收")
    void claimWhenFreeOrSelf() {
        stubTaskQuery(taskWithAssignee("t-5", "pi-5", null), taskWithAssignee("t-5", "pi-5", "alice"));

        service.claim("t-5", "alice");
        service.claim("t-5", "alice");

        verify(taskService, org.mockito.Mockito.times(2)).claim("t-5", "alice");
    }

    @Test
    @DisplayName("释放/委派/回办：都先校验任务存在再透传")
    void unclaimDelegateResolve() {
        stubTaskQuery(task("t-6", "pi-6"));
        service.unclaim("t-6");
        verify(taskService).setAssignee("t-6", null);

        stubTaskQuery(task("t-7", "pi-7"));
        service.delegate("t-7", "bob");
        verify(taskService).delegateTask("t-7", "bob");

        stubTaskQuery(task("t-8", "pi-8"));
        service.resolve("t-8", null);
        verify(taskService).resolveTask("t-8", Map.of());

        stubTaskQuery(task("t-9", "pi-9"));
        service.resolve("t-9", Map.of("ok", true));
        verify(taskService).resolveTask("t-9", Map.of("ok", true));
    }

    @Test
    @DisplayName("完成：没有认证用户时评论作者取任务签收人")
    void completeUsesAssigneeWhenNoAuthentication() {
        stubTaskQuery(taskWithAssignee("t-10", "pi-10", "alice"));
        when(identityService.getCurrentAuthentication()).thenReturn(null);

        service.complete("t-10", new CompleteTaskRequest(Map.of("approved", true), "同意"));

        verify(taskService).createComment("t-10", "pi-10", "alice: 同意");
        verify(taskService).complete("t-10", Map.of("approved", true));
    }

    @Test
    @DisplayName("完成：有认证用户时用认证 userId；评论为空不写 comment")
    void completeUsesAuthenticationAndSkipsBlankComment() {
        stubTaskQuery(taskWithAssignee("t-11", "pi-11", "bob"));
        Authentication authentication = new Authentication("alice", null);
        when(identityService.getCurrentAuthentication()).thenReturn(authentication);

        service.complete("t-11", new CompleteTaskRequest(null, "  "));
        service.complete("t-11", null);

        verify(taskService, never()).createComment(anyString(), anyString(), anyString());
        verify(taskService, org.mockito.Mockito.times(2)).complete("t-11", Map.of());
    }

    @Test
    @DisplayName("完成：带意见且已认证时，评论作者用认证用户而不是签收人")
    void completeUsesAuthenticatedUserAsCommentAuthor() {
        stubTaskQuery(taskWithAssignee("t-16", "pi-16", "bob"));
        when(identityService.getCurrentAuthentication()).thenReturn(new Authentication("alice", null));

        service.complete("t-16", new CompleteTaskRequest(Map.of("approved", true), "同意"));

        verify(taskService).createComment("t-16", "pi-16", "alice: 同意");
    }

    @Test
    @DisplayName("完成：既没有认证也没有签收人时作者写 system")
    void completeFallsBackToSystemAuthor() {
        stubTaskQuery(taskWithAssignee("t-12", "pi-12", null));
        when(identityService.getCurrentAuthentication()).thenReturn(null);

        service.complete("t-12", new CompleteTaskRequest(Map.of(), "ok"));

        verify(taskService).createComment("t-12", "pi-12", "system: ok");
    }

    @Test
    @DisplayName("分页：过滤条件都是空白串时一律不下推（空白不等于'查空'，会把待办查成全表）")
    void pageSkipsBlankFilters() {
        TaskQuery query = mock(TaskQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        Task task = task("t-13", null);
        when(task.getProcessDefinitionId()).thenReturn(null);
        when(taskService.createTaskQuery()).thenReturn(query);
        when(query.count()).thenReturn(1L);
        when(query.listPage(0, 20)).thenReturn(List.of(task));
        when(taskService.getIdentityLinksForTask("t-13")).thenReturn(List.of());

        service.page("  ", "  ", "  ", "  ", "  ", 1, 20);

        verify(query, never()).taskAssignee(anyString());
        verify(query, never()).taskCandidateUser(anyString());
        verify(query, never()).taskCandidateGroup(anyString());
        verify(query, never()).processDefinitionKey(anyString());
        verify(query, never()).processInstanceId(anyString());
        verify(runtimeService, never()).createProcessInstanceQuery();
    }

    @Test
    @DisplayName("完成：请求带变量但没给意见时不写 comment，变量照常提交")
    void completeWithoutCommentSkipsComment() {
        stubTaskQuery(taskWithAssignee("t-14", "pi-14", "alice"));
        when(identityService.getCurrentAuthentication()).thenReturn(null);

        service.complete("t-14", new CompleteTaskRequest(Map.of("approved", false), null));

        verify(taskService, never()).createComment(anyString(), anyString(), anyString());
        verify(taskService).complete("t-14", Map.of("approved", false));
    }

    @Test
    @DisplayName("视图：有到期时间时原样映射成 Instant")
    void taskWithDueDateMapsToInstant() {
        TaskQuery query = mock(TaskQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        Task task = task("t-17", null);
        when(task.getProcessDefinitionId()).thenReturn(null);
        when(task.getDueDate()).thenReturn(Date.from(Instant.parse("2026-01-03T00:00:00Z")));
        when(taskService.createTaskQuery()).thenReturn(query);
        when(query.count()).thenReturn(1L);
        when(query.listPage(0, 20)).thenReturn(List.of(task));
        when(taskService.getIdentityLinksForTask("t-17")).thenReturn(List.of());

        TaskView view = service.page(null, null, null, null, null, 1, 20).items().getFirst();

        assertThat(view.dueDate()).isEqualTo(Instant.parse("2026-01-03T00:00:00Z"));
    }

    @Test
    @DisplayName("视图：任务到期时间与创建时间缺失时给 null，不给 1970")
    void taskWithoutTimesMapsToNull() {
        TaskQuery query = mock(TaskQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        Task task = task("t-15", null);
        when(task.getProcessDefinitionId()).thenReturn(null);
        when(task.getCreateTime()).thenReturn(null);
        when(task.getDueDate()).thenReturn(null);
        when(taskService.createTaskQuery()).thenReturn(query);
        when(query.count()).thenReturn(1L);
        when(query.listPage(0, 20)).thenReturn(List.of(task));
        when(taskService.getIdentityLinksForTask("t-15")).thenReturn(List.of());

        TaskView view = service.page(null, null, null, null, null, 1, 20).items().getFirst();

        assertThat(view.createTime()).isNull();
        assertThat(view.dueDate()).isNull();
    }

    private void stubTaskQuery(Task... results) {
        TaskQuery query = mock(TaskQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(taskService.createTaskQuery()).thenReturn(query);
        if (results.length == 1) {
            when(query.singleResult()).thenReturn(results[0]);
        } else {
            org.mockito.Mockito.lenient().when(query.singleResult()).thenReturn(results[0], results[1]);
        }
    }

    private static Task task(String id, String processInstanceId) {
        return taskWithAssignee(id, processInstanceId, null);
    }

    private static Task taskWithAssignee(String id, String processInstanceId, String assignee) {
        Task task = mock(Task.class);
        when(task.getId()).thenReturn(id);
        when(task.getTaskDefinitionKey()).thenReturn("manager-approve");
        when(task.getName()).thenReturn("经理审批");
        when(task.getAssignee()).thenReturn(assignee);
        when(task.getOwner()).thenReturn(null);
        when(task.getCreateTime()).thenReturn(Date.from(Instant.parse("2026-01-01T00:00:00Z")));
        when(task.getPriority()).thenReturn(50);
        when(task.getProcessInstanceId()).thenReturn(processInstanceId);
        when(task.getProcessDefinitionId()).thenReturn("leaveApproval:1:1");
        return task;
    }

    private static IdentityLink link(String type, String groupId) {
        IdentityLink link = mock(IdentityLink.class);
        when(link.getType()).thenReturn(type);
        when(link.getGroupId()).thenReturn(groupId);
        return link;
    }

    @Test
    @DisplayName("签收：userId 前后空白去掉后再交给引擎，否则 \" liu \" 和 \"liu\" 成了两个人")
    void claimTrimsUserId() {
        stubTaskQuery(taskWithAssignee("t-20", "pi-20", null));

        service.claim("t-20", "  liu  ");

        verify(taskService).claim("t-20", "liu");
    }

    @Test
    @DisplayName("签收：userId 全是空白直接 400，不下发引擎（空串会把任务签给\"没人\"，从此锁死）")
    void claimRejectsBlankUserId() {
        assertThatThrownBy(() -> service.claim("t-21", "   "))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("userId 不能为空")
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode()).isEqualTo(ErrorCode.INVALID_ARGUMENT));

        verify(taskService, never()).claim(anyString(), anyString());
    }

    @Test
    @DisplayName("签收：userId 超过 255 列宽直接 400（引擎会把它写进 varchar(255) 的 ASSIGNEE_，超了是 MySQL 500）")
    void claimRejectsOverlongUserId() {
        String longUserId = "u".repeat(300);

        assertThatThrownBy(() -> service.claim("t-22", longUserId))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("255")
                .hasMessageContaining("300")
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode()).isEqualTo(ErrorCode.INVALID_ARGUMENT));

        verify(taskService, never()).claim(anyString(), anyString());
    }

    @Test
    @DisplayName("签收：库里遗留的空串 assignee 当作未签收，不能把任务永远锁死")
    void claimTreatsBlankStoredAssigneeAsFree() {
        stubTaskQuery(taskWithAssignee("t-23", "pi-23", ""));

        service.claim("t-23", "alice");

        verify(taskService).claim("t-23", "alice");
    }

    @Test
    @DisplayName("委派：userId 空白或超长同样 400，不调 delegateTask")
    void delegateRejectsInvalidUserId() {
        assertThatThrownBy(() -> service.delegate("t-24", ""))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode()).isEqualTo(ErrorCode.INVALID_ARGUMENT));
        assertThatThrownBy(() -> service.delegate("t-24", "u".repeat(300)))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("255");

        verify(taskService, never()).delegateTask(anyString(), anyString());
    }

    @Test
    @DisplayName("分页：assignee 过滤条件先 trim 再下推，与签收时的规范化口径一致")
    void pageTrimsAssigneeFilter() {
        TaskQuery query = mock(TaskQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(taskService.createTaskQuery()).thenReturn(query);
        when(query.count()).thenReturn(0L);
        when(query.listPage(0, 20)).thenReturn(List.of());

        service.page("  liu  ", null, null, null, null, 1, 20);

        verify(query).taskAssignee("liu");
    }

    @Test
    @DisplayName("userId 恰好 255 字符是合法上界，原样交给引擎")
    void userIdAtTheColumnWidthIsAccepted() {
        stubTaskQuery(taskWithAssignee("t-23", "pi-23", null));
        String exact255 = "u".repeat(255);

        service.claim("t-23", exact255);

        verify(taskService).claim("t-23", exact255);
    }
}