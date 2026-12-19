package org.asura.flowable.converter;

import org.asura.flowable.web.dto.ActivityView;
import org.asura.flowable.web.dto.ProcessDefinitionView;
import org.asura.flowable.web.dto.ProcessInstanceView;
import org.asura.flowable.web.dto.TaskHistoryView;
import org.asura.flowable.web.dto.TaskView;
import org.flowable.engine.HistoryService;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.flowable.engine.history.HistoricActivityInstance;
import org.flowable.engine.history.HistoricActivityInstanceQuery;
import org.flowable.engine.history.HistoricProcessInstance;
import org.flowable.engine.history.HistoricProcessInstanceQuery;
import org.flowable.engine.repository.Deployment;
import org.flowable.engine.repository.DeploymentQuery;
import org.flowable.engine.repository.ProcessDefinition;
import org.flowable.engine.repository.ProcessDefinitionQuery;
import org.flowable.engine.runtime.ProcessInstance;
import org.flowable.engine.runtime.ProcessInstanceQuery;
import org.flowable.identitylink.api.IdentityLink;
import org.flowable.task.api.Task;
import org.flowable.task.api.history.HistoricTaskInstance;
import org.flowable.variable.api.history.HistoricVariableInstance;
import org.flowable.variable.api.history.HistoricVariableInstanceQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Answers.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/**
 * 视图转换：引擎对象 → 对外 DTO。所有回查都 mock 掉，不启引擎。
 *
 * <p>这里最容易错的两处：Flowable 的实例状态是小写字符串（大写 switch 会全落 default），
 * 任务所属实例可能已经结束（businessKey 要回退到历史表）。
 */
class WorkflowViewConverterTest {

    private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant END = Instant.parse("2026-01-01T01:00:00Z");

    private RepositoryService repositoryService;
    private RuntimeService runtimeService;
    private TaskService taskService;
    private HistoryService historyService;
    private WorkflowViewConverter converter;

    @BeforeEach
    void setUp() {
        repositoryService = mock(RepositoryService.class);
        runtimeService = mock(RuntimeService.class);
        taskService = mock(TaskService.class);
        historyService = mock(HistoryService.class);
        converter = new WorkflowViewConverter(repositoryService, runtimeService, taskService, historyService);
    }

    @Test
    @DisplayName("运行中实例：带定义名、状态 running、发起人与全部变量")
    void runningInstance() {
        ProcessInstance instance = mock(ProcessInstance.class);
        when(instance.getId()).thenReturn("pi-1");
        when(instance.getProcessDefinitionId()).thenReturn("leave:1:1");
        when(instance.getProcessDefinitionKey()).thenReturn("leave");
        when(instance.getBusinessKey()).thenReturn("BK-1");
        when(instance.isSuspended()).thenReturn(false);
        when(instance.getStartTime()).thenReturn(Date.from(START));
        ProcessDefinitionQuery query = mock(ProcessDefinitionQuery.class, withSettings().defaultAnswer(RETURNS_SELF));
        when(repositoryService.createProcessDefinitionQuery()).thenReturn(query);
        ProcessDefinition definition = mock(ProcessDefinition.class);
        when(definition.getName()).thenReturn("请假流程");
        when(query.singleResult()).thenReturn(definition);
        when(runtimeService.getVariable("pi-1", "initiator")).thenReturn("alice");
        when(runtimeService.getVariables("pi-1")).thenReturn(Map.of("days", 2));

        ProcessInstanceView view = converter.toView(instance);

        assertThat(view.processInstanceId()).isEqualTo("pi-1");
        assertThat(view.processDefinitionName()).isEqualTo("请假流程");
        assertThat(view.status()).isEqualTo("running");
        assertThat(view.statusDescription()).isEqualTo("运行中");
        assertThat(view.initiator()).isEqualTo("alice");
        assertThat(view.variables()).containsEntry("days", 2);
        assertThat(view.startTime()).isEqualTo(START);
        assertThat(view.endTime()).isNull();
    }

    @Test
    @DisplayName("挂起实例：状态 suspended，定义查不到时名称为 null")
    void suspendedInstanceWithoutDefinition() {
        ProcessInstance instance = mock(ProcessInstance.class);
        when(instance.getId()).thenReturn("pi-2");
        when(instance.isSuspended()).thenReturn(true);
        ProcessDefinitionQuery query = mock(ProcessDefinitionQuery.class, withSettings().defaultAnswer(RETURNS_SELF));
        when(repositoryService.createProcessDefinitionQuery()).thenReturn(query);
        when(query.singleResult()).thenReturn(null);

        ProcessInstanceView view = converter.toView(instance);

        assertThat(view.status()).isEqualTo("suspended");
        assertThat(view.processDefinitionName()).isNull();
        assertThat(view.startTime()).isNull();
    }

    @Test
    @DisplayName("实例状态字符串：completed/suspended/cancelled/两种 terminated/未知/null")
    void historicStatusMapping() {
        assertThat(statusOf("completed")).isEqualTo("completed");
        assertThat(statusOf("SUSPENDED")).isEqualTo("suspended");
        assertThat(statusOf("cancelled")).isEqualTo("terminated");
        assertThat(statusOf("externally_terminated")).isEqualTo("terminated");
        assertThat(statusOf("internally_terminated")).isEqualTo("terminated");
        assertThat(statusOf("active")).isEqualTo("running");
        assertThat(statusOf("something-new")).isEqualTo("running");
        assertThat(statusOf(null)).isEqualTo("running");
    }

    @Test
    @DisplayName("历史实例：名称/起止时间/删除原因/发起人/变量都从历史表来")
    void historicInstance() {
        HistoricProcessInstance instance = mock(HistoricProcessInstance.class);
        when(instance.getId()).thenReturn("pi-3");
        when(instance.getProcessDefinitionId()).thenReturn("leave:1:1");
        when(instance.getProcessDefinitionKey()).thenReturn("leave");
        when(instance.getProcessDefinitionName()).thenReturn("请假流程");
        when(instance.getBusinessKey()).thenReturn("BK-3");
        when(instance.getState()).thenReturn("completed");
        when(instance.getStartTime()).thenReturn(Date.from(START));
        when(instance.getEndTime()).thenReturn(Date.from(END));
        when(instance.getDeleteReason()).thenReturn("审批完成");
        HistoricVariableInstanceQuery variableQuery = mock(HistoricVariableInstanceQuery.class, withSettings().defaultAnswer(RETURNS_SELF));
        when(historyService.createHistoricVariableInstanceQuery()).thenReturn(variableQuery);
        HistoricVariableInstance initiator = variable("initiator", "alice");
        HistoricVariableInstance days = variable("days", 2);
        when(variableQuery.singleResult()).thenReturn(initiator);
        when(variableQuery.list()).thenReturn(List.of(days));

        ProcessInstanceView view = converter.toView(instance);

        assertThat(view.status()).isEqualTo("completed");
        assertThat(view.processDefinitionName()).isEqualTo("请假流程");
        assertThat(view.initiator()).isEqualTo("alice");
        assertThat(view.variables()).containsEntry("days", 2);
        assertThat(view.startTime()).isEqualTo(START);
        assertThat(view.endTime()).isEqualTo(END);
        assertThat(view.deleteReason()).isEqualTo("审批完成");
    }

    @Test
    @DisplayName("任务视图：候选人和候选组只取 candidate 类型，空值不塞进列表")
    void taskWithIdentityLinks() {
        Task task = mock(Task.class);
        when(task.getId()).thenReturn("t-1");
        when(task.getName()).thenReturn("经理审批");
        when(task.getTaskDefinitionKey()).thenReturn("manager-approve");
        when(task.getDescription()).thenReturn("请审批");
        when(task.getProcessInstanceId()).thenReturn("pi-4");
        when(task.getProcessDefinitionId()).thenReturn("leave:1:1");
        when(task.getAssignee()).thenReturn("bob");
        when(task.getCreateTime()).thenReturn(Date.from(START));
        when(task.getDueDate()).thenReturn(Date.from(END));
        when(task.getPriority()).thenReturn(50);
        ProcessDefinition definition = mock(ProcessDefinition.class);
        when(definition.getKey()).thenReturn("leave");
        when(definition.getName()).thenReturn("请假流程");
        ProcessDefinitionQuery definitionQuery = mock(ProcessDefinitionQuery.class, withSettings().defaultAnswer(RETURNS_SELF));
        when(repositoryService.createProcessDefinitionQuery()).thenReturn(definitionQuery);
        when(definitionQuery.singleResult()).thenReturn(definition);
        IdentityLink alice = link("candidate", "alice", null);
        IdentityLink managers = link("candidate", null, "managers");
        IdentityLink empty = link("candidate", null, null);
        IdentityLink participant = link("participant", "carol", "hr");
        when(taskService.getIdentityLinksForTask("t-1")).thenReturn(List.of(alice, managers, empty, participant));
        stubBusinessKey("pi-4", "BK-4", null);

        TaskView view = converter.toView(task);

        assertThat(view.taskId()).isEqualTo("t-1");
        assertThat(view.processDefinitionKey()).isEqualTo("leave");
        assertThat(view.processDefinitionName()).isEqualTo("请假流程");
        assertThat(view.candidateUsers()).containsExactly("alice");
        assertThat(view.candidateGroups()).containsExactly("managers");
        assertThat(view.businessKey()).isEqualTo("BK-4");
        assertThat(view.createTime()).isEqualTo(START);
        assertThat(view.dueDate()).isEqualTo(END);
        assertThat(view.priority()).isEqualTo(50);
    }

    @Test
    @DisplayName("任务视图：定义与实例都查不到时相关字段为 null")
    void taskWithoutDefinitionOrInstance() {
        Task task = mock(Task.class);
        when(task.getId()).thenReturn("t-2");
        when(task.getProcessInstanceId()).thenReturn("pi-5");
        when(task.getProcessDefinitionId()).thenReturn(null);
        when(taskService.getIdentityLinksForTask("t-2")).thenReturn(List.of());
        stubBusinessKey("pi-5", null, null);

        TaskView view = converter.toView(task);

        assertThat(view.processDefinitionKey()).isNull();
        assertThat(view.businessKey()).isNull();
        assertThat(view.candidateUsers()).isEmpty();
        assertThat(view.candidateGroups()).isEmpty();
    }

    @Test
    @DisplayName("businessKey：运行实例优先；没有运行实例回退历史；都没有返回 null")
    void businessKeyFallback() {
        stubBusinessKey("pi-6", "RUN-6", "HIS-6");
        assertThat(converter.businessKeyOf("pi-6")).isEqualTo("RUN-6");

        stubBusinessKey("pi-7", null, "HIS-7");
        assertThat(converter.businessKeyOf("pi-7")).isEqualTo("HIS-7");

        stubBusinessKey("pi-8", null, null);
        assertThat(converter.businessKeyOf("pi-8")).isNull();
    }

    @Test
    @DisplayName("流程定义视图：部署时间从 deployment 回查，查不到时为 null")
    void definitionView() {
        ProcessDefinition definition = mock(ProcessDefinition.class);
        when(definition.getId()).thenReturn("leave:1:1");
        when(definition.getKey()).thenReturn("leave");
        when(definition.getName()).thenReturn("请假流程");
        when(definition.getVersion()).thenReturn(1);
        when(definition.getDescription()).thenReturn("示例");
        when(definition.getDeploymentId()).thenReturn("dep-1");
        when(definition.getResourceName()).thenReturn("processes/leave.bpmn20.xml");
        when(definition.isSuspended()).thenReturn(false);
        DeploymentQuery query = mock(DeploymentQuery.class, withSettings().defaultAnswer(RETURNS_SELF));
        when(repositoryService.createDeploymentQuery()).thenReturn(query);
        Deployment deployment = mock(Deployment.class);
        when(deployment.getDeploymentTime()).thenReturn(Date.from(START));
        when(query.singleResult()).thenReturn(deployment);

        ProcessDefinitionView view = converter.toView(definition);

        assertThat(view.processDefinitionId()).isEqualTo("leave:1:1");
        assertThat(view.deploymentTime()).isEqualTo(START);
        verify(query).deploymentId("dep-1");

        when(query.singleResult()).thenReturn(null);
        assertThat(converter.toView(definition).deploymentTime()).isNull();
    }

    @Test
    @DisplayName("历史任务/活动：时间缺失时为 null，字段原样映射")
    void historyViews() {
        HistoricTaskInstance task = mock(HistoricTaskInstance.class);
        when(task.getId()).thenReturn("t-3");
        when(task.getName()).thenReturn("归档");
        when(task.getTaskDefinitionKey()).thenReturn("archive");
        when(task.getAssignee()).thenReturn("system");
        when(task.getDurationInMillis()).thenReturn(1000L);

        TaskHistoryView taskView = converter.toHistoryView(task, "同意");

        assertThat(taskView.startTime()).isNull();
        assertThat(taskView.endTime()).isNull();
        assertThat(taskView.comment()).isEqualTo("同意");

        HistoricActivityInstance activity = mock(HistoricActivityInstance.class);
        when(activity.getActivityId()).thenReturn("start");
        when(activity.getActivityName()).thenReturn("开始");
        when(activity.getActivityType()).thenReturn("startEvent");
        when(activity.getAssignee()).thenReturn(null);
        when(activity.getDurationInMillis()).thenReturn(0L);

        ActivityView activityView = converter.toActivityView(activity);

        assertThat(activityView.activityId()).isEqualTo("start");
        assertThat(activityView.startTime()).isNull();
        assertThat(activityView.durationInMillis()).isZero();
    }

    @Test
    @DisplayName("历史变量查不到时 initiator 与变量为 null / 空 Map")
    void historicVariablesMissing() {
        HistoricProcessInstance instance = mock(HistoricProcessInstance.class);
        when(instance.getId()).thenReturn("pi-9");
        when(instance.getState()).thenReturn("cancelled");
        HistoricVariableInstanceQuery query = mock(HistoricVariableInstanceQuery.class, withSettings().defaultAnswer(RETURNS_SELF));
        when(historyService.createHistoricVariableInstanceQuery()).thenReturn(query);
        when(query.singleResult()).thenReturn(null);
        when(query.list()).thenReturn(List.of());

        ProcessInstanceView view = converter.toView(instance);

        assertThat(view.status()).isEqualTo("terminated");
        assertThat(view.initiator()).isNull();
        assertThat(view.variables()).isEmpty();
    }

    private String statusOf(String state) {
        HistoricProcessInstance instance = mock(HistoricProcessInstance.class);
        when(instance.getState()).thenReturn(state);
        HistoricVariableInstanceQuery query = mock(HistoricVariableInstanceQuery.class, withSettings().defaultAnswer(RETURNS_SELF));
        when(historyService.createHistoricVariableInstanceQuery()).thenReturn(query);
        when(query.singleResult()).thenReturn(null);
        when(query.list()).thenReturn(List.of());
        return converter.toView(instance).status();
    }

    private static HistoricVariableInstance variable(String name, Object value) {
        HistoricVariableInstance variable = mock(HistoricVariableInstance.class);
        when(variable.getVariableName()).thenReturn(name);
        when(variable.getValue()).thenReturn(value);
        return variable;
    }

    private static IdentityLink link(String type, String userId, String groupId) {
        IdentityLink link = mock(IdentityLink.class);
        when(link.getType()).thenReturn(type);
        when(link.getUserId()).thenReturn(userId);
        when(link.getGroupId()).thenReturn(groupId);
        return link;
    }

    private void stubBusinessKey(String processInstanceId, String runningKey, String historicKey) {
        ProcessInstanceQuery runtimeQuery = mock(ProcessInstanceQuery.class, withSettings().defaultAnswer(RETURNS_SELF));
        when(runtimeService.createProcessInstanceQuery()).thenReturn(runtimeQuery);
        ProcessInstance running = runningKey == null ? null : mock(ProcessInstance.class);
        if (running != null) {
            when(running.getBusinessKey()).thenReturn(runningKey);
        }
        when(runtimeQuery.singleResult()).thenReturn(running);
        HistoricProcessInstanceQuery historicQuery = mock(HistoricProcessInstanceQuery.class, withSettings().defaultAnswer(RETURNS_SELF));
        when(historyService.createHistoricProcessInstanceQuery()).thenReturn(historicQuery);
        HistoricProcessInstance historic = historicKey == null ? null : mock(HistoricProcessInstance.class);
        if (historic != null) {
            when(historic.getBusinessKey()).thenReturn(historicKey);
        }
        when(historicQuery.singleResult()).thenReturn(historic);
    }
}