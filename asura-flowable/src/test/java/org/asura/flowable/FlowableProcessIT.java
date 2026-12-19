package org.asura.flowable;

import org.asura.flowable.domain.ProcessStatus;
import org.asura.flowable.exception.WorkflowException;
import org.asura.flowable.service.ProcessDefinitionService;
import org.asura.flowable.service.ProcessDiagramService;
import org.asura.flowable.service.ProcessHistoryService;
import org.asura.flowable.service.ProcessInstanceService;
import org.asura.flowable.service.WorkflowTaskService;
import org.asura.flowable.web.dto.CompleteTaskRequest;
import org.asura.flowable.web.dto.PageResult;
import org.asura.flowable.web.dto.ProcessDefinitionView;
import org.asura.flowable.web.dto.ProcessInstanceView;
import org.asura.flowable.web.dto.StartProcessRequest;
import org.asura.flowable.web.dto.TaskHistoryView;
import org.asura.flowable.web.dto.TaskQueryRequest;
import org.asura.flowable.web.dto.TaskView;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.asura.flowable.testsupport.AbstractFlowableIT;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 请假流程端到端行为测试。
 *
 * <p>断言落在业务结果上：流程是否结束、任务落在哪个候选组、历史轨迹经过了哪些节点、
 * 审批意见有没有落盘。执行器在 application.yml 里关掉，流程全程同步推进，不用 sleep。
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class FlowableProcessIT extends AbstractFlowableIT {

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        register(registry);
    }

    private static final String PROCESS_KEY = "leaveApproval";

    @Autowired
    private ProcessInstanceService processInstanceService;
    @Autowired
    private WorkflowTaskService workflowTaskService;
    @Autowired
    private ProcessDefinitionService processDefinitionService;
    @Autowired
    private ProcessHistoryService processHistoryService;
    @Autowired
    private ProcessDiagramService processDiagramService;
    @Autowired
    private TaskService taskService;
    @Autowired
    private RuntimeService runtimeService;

    @Test
    @DisplayName("启动时自动部署 processes 目录下的流程定义")
    void definitionDeployedOnStartup() {
        PageResult<ProcessDefinitionView> page = processDefinitionService.query(PROCESS_KEY, 1, 10);

        assertThat(page.totalElements()).isEqualTo(1);
        assertThat(page.content().getFirst().processDefinitionKey()).isEqualTo(PROCESS_KEY);
        assertThat(page.content().getFirst().suspended()).isFalse();
    }

    @Test
    @DisplayName("经理通过 → HR 通过 → 归档：实例结束，轨迹覆盖三个业务节点")
    void approvedAllTheWay() {
        String businessKey = newKey();
        ProcessInstanceView instance = start(businessKey);

        approveFirstTask(instance.processInstanceId(), "同意");
        approveFirstTask(instance.processInstanceId(), "HR 同意");

        assertThat(runtimeService.createProcessInstanceQuery()
                .processInstanceId(instance.processInstanceId()).count()).isZero();

        assertThat(processHistoryService.tasks(instance.processInstanceId()))
                .extracting(TaskHistoryView::taskKey)
                .containsExactly("managerApprovalTask", "hrApprovalTask");

        assertThat(processHistoryService.activities(instance.processInstanceId()))
                .extracting(activity -> activity.activityId())
                .contains("startEvent", "managerApprovalTask", "hrApprovalTask", "archiveLeaveTask");

        // 归档是 serviceTask，跑完会写 archived=true，说明 delegateExpression 真的绑定到了 Spring Bean
        assertThat(processInstanceService.getVariables(instance.processInstanceId()))
                .containsEntry("archived", true);
    }

    @Test
    @DisplayName("经理驳回：走驳回分支直接结束，不再产生 HR 任务")
    void rejectedAtManager() {
        ProcessInstanceView instance = start(newKey());

        rejectFirstTask(instance.processInstanceId(), "不同意");

        assertThat(runtimeService.createProcessInstanceQuery()
                .processInstanceId(instance.processInstanceId()).count()).isZero();
        assertThat(processHistoryService.tasks(instance.processInstanceId()))
                .extracting(TaskHistoryView::taskKey)
                .containsExactly("managerApprovalTask");
    }

    @Test
    @DisplayName("审批意见写进历史任务")
    void commentPersistedInHistory() {
        ProcessInstanceView instance = start(newKey());

        approveFirstTask(instance.processInstanceId(), "部门经理同意");

        // 历史任务查询同时包含已办和仍在办的节点，所以要按节点过滤
        assertThat(processHistoryService.tasks(instance.processInstanceId()))
                .filteredOn(task -> "managerApprovalTask".equals(task.taskKey()))
                .singleElement()
                .extracting(TaskHistoryView::comment)
                .isEqualTo("部门经理同意");
    }

    @Test
    @DisplayName("待办任务带出候选组与流程定义信息")
    void taskCarriesCandidateGroup() {
        ProcessInstanceView instance = start(newKey());

        TaskView task = firstTask(instance.processInstanceId());

        assertThat(task.candidateGroups()).containsExactly("manager");
        assertThat(task.processDefinitionKey()).isEqualTo(PROCESS_KEY);
        assertThat(task.taskName()).isEqualTo("部门经理审批");
    }

    @Test
    @DisplayName("流程结束后仍能查到实例，状态 completed 且带结束时间")
    void completedInstanceRemainsQueryable() {
        ProcessInstanceView instance = start(newKey());
        rejectFirstTask(instance.processInstanceId(), "不同意");

        ProcessInstanceView completed = processInstanceService.get(instance.processInstanceId());

        assertThat(completed.status()).isEqualTo(ProcessStatus.COMPLETED.getCode());
        assertThat(completed.endTime()).isNotNull();
        assertThat(completed.businessKey()).startsWith("LEAVE-");
    }

    @Test
    @DisplayName("人工终止：状态为 terminated 并记录终止原因")
    void terminatedInstanceRecordsReason() {
        ProcessInstanceView instance = start(newKey());

        processInstanceService.terminate(instance.processInstanceId(), "申请人撤回");

        ProcessInstanceView terminated = processInstanceService.get(instance.processInstanceId());
        assertThat(terminated.status()).isEqualTo(ProcessStatus.TERMINATED.getCode());
        assertThat(terminated.deleteReason()).isEqualTo("申请人撤回");
    }

    @Test
    @DisplayName("生成流程定义图：返回非空 PNG")
    void diagramIsPng() {
        String definitionId = processDefinitionService.query(PROCESS_KEY, 1, 10)
                .content().getFirst().processDefinitionId();

        byte[] png = processDiagramService.definitionDiagram(definitionId);

        assertThat(png).hasSizeGreaterThan(100);
        assertThat(png[0] & 0xFF).isEqualTo(0x89);
        assertThat(png[1]).isEqualTo((byte) 'P');
    }

    @Test
    @DisplayName("挂起流程定义后不能再发起，激活后恢复")
    void suspendedDefinitionCannotStart() {
        ProcessDefinitionView definition = processDefinitionService.query(PROCESS_KEY, 1, 10)
                .content().getFirst();
        processDefinitionService.suspend(definition.processDefinitionId());
        try {
            assertThatThrownBy(() -> start(newKey()))
                    .hasMessageContaining("流程无法发起");
        } finally {
            processDefinitionService.activate(definition.processDefinitionId());
        }

        assertThat(processDefinitionService.query(PROCESS_KEY, 1, 10)
                .content().getFirst().suspended()).isFalse();
    }

    @Test
    @DisplayName("分页参数越界直接拒绝，不去查引擎")
    void invalidPageRejected() {
        assertThatThrownBy(() -> workflowTaskService.query(new TaskQueryRequest(
                null, null, null, null, null, null, null, null, null), 0, 10))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("page");
        assertThatThrownBy(() -> processDefinitionService.query(PROCESS_KEY, 1, 101))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("size");
    }

    @Test
    @DisplayName("审批失败时意见跟着回滚：挂起状态下 complete 409，不留下孤儿意见")
    void failedCompleteRollsBackComment() {
        ProcessInstanceView instance = start(newKey());
        TaskView task = firstTask(instance.processInstanceId());
        taskService.claim(task.taskId(), "approver");

        processInstanceService.suspend(instance.processInstanceId());
        try {
            assertThatThrownBy(() -> workflowTaskService.complete(task.taskId(),
                    new CompleteTaskRequest("approve", "同意", null)))
                    .isInstanceOf(WorkflowException.class)
                    .satisfies(e -> assertThat(((WorkflowException) e).getCode()).isEqualTo("TASK_NOT_OPERABLE"));
        } finally {
            processInstanceService.activate(instance.processInstanceId());
        }

        assertThat(taskService.getProcessInstanceComments(instance.processInstanceId())).isEmpty();
        assertThat(firstTask(instance.processInstanceId()).taskId()).isEqualTo(task.taskId());
    }

    @Test
    @DisplayName("挂起实例下签收：409 TASK_NOT_OPERABLE，不是「已被签收」")
    void claimOnSuspendedInstanceIsNotAlreadyClaimed() {
        ProcessInstanceView instance = start(newKey());
        TaskView task = firstTask(instance.processInstanceId());
        processInstanceService.suspend(instance.processInstanceId());
        try {
            assertThatThrownBy(() -> workflowTaskService.claim(task.taskId(), "alice"))
                    .isInstanceOf(WorkflowException.class)
                    .satisfies(e -> assertThat(((WorkflowException) e).getCode()).isEqualTo("TASK_NOT_OPERABLE"));
        } finally {
            processInstanceService.activate(instance.processInstanceId());
        }
    }

    @Test
    @DisplayName("委派后不能直接完成：先签收 → 委派给 bob → 409 TASK_DELEGATED → 交回 → 委派人完成")
    void delegatedTaskMustBeResolvedBeforeComplete() {
        ProcessInstanceView instance = start(newKey());
        TaskView task = firstTask(instance.processInstanceId());
        workflowTaskService.claim(task.taskId(), "alice");
        workflowTaskService.delegate(task.taskId(), "bob", "帮我看看");

        assertThatThrownBy(() -> workflowTaskService.complete(task.taskId(),
                new CompleteTaskRequest("approve", "同意", null)))
                .isInstanceOf(WorkflowException.class)
                .satisfies(e -> assertThat(((WorkflowException) e).getCode()).isEqualTo("TASK_DELEGATED"));
        assertThat(workflowTaskService.get(task.taskId()).assignee()).isEqualTo("bob");

        workflowTaskService.resolve(task.taskId(), "看过了，可以批");

        TaskView returned = workflowTaskService.get(task.taskId());
        assertThat(returned.assignee()).isEqualTo("alice");

        workflowTaskService.complete(task.taskId(), new CompleteTaskRequest("approve", "同意", null));

        assertThat(processHistoryService.tasks(instance.processInstanceId()))
                .extracting(TaskHistoryView::taskKey)
                .contains("managerApprovalTask", "hrApprovalTask");
    }

    @Test
    @DisplayName("流程结束后实例图仍能生成，不再 404")
    void completedInstanceDiagramStillRenders() {
        ProcessInstanceView instance = start(newKey());
        rejectFirstTask(instance.processInstanceId(), "不同意");

        byte[] png = processDiagramService.instanceDiagram(instance.processInstanceId());

        assertThat(png).hasSizeGreaterThan(100);
        assertThat(png[0] & 0xFF).isEqualTo(0x89);
    }

    private ProcessInstanceView start(String businessKey) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("applicant", "alice");
        variables.put("days", 2);
        return processInstanceService.start(new StartProcessRequest(
                PROCESS_KEY, businessKey, "alice", variables));
    }

    private TaskView firstTask(String processInstanceId) {
        PageResult<TaskView> page = workflowTaskService.query(new TaskQueryRequest(
                null, null, processInstanceId, null, null, null, null, null, null), 1, 10);
        assertThat(page.content()).as("流程实例 %s 当前应有待办任务", processInstanceId).isNotEmpty();
        return page.content().getFirst();
    }

    private void approveFirstTask(String processInstanceId, String comment) {
        complete(processInstanceId, "approve", comment);
    }

    private void rejectFirstTask(String processInstanceId, String comment) {
        complete(processInstanceId, "reject", comment);
    }

    private void complete(String processInstanceId, String action, String comment) {
        String taskId = firstTask(processInstanceId).taskId();
        taskService.claim(taskId, "approver");
        workflowTaskService.complete(taskId, new CompleteTaskRequest(action, comment, null));
    }

    private String newKey() {
        return "LEAVE-" + UUID.randomUUID();
    }
}