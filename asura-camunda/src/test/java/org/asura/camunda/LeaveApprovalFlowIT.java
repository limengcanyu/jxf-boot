package org.asura.camunda;

import org.asura.camunda.dto.CompleteTaskRequest;
import org.asura.camunda.domain.LeaveRequest;
import org.asura.camunda.domain.LeaveRequestService;
import org.asura.camunda.process.HistoryQueryService;
import org.asura.camunda.process.WorkflowTaskService;
import org.camunda.bpm.engine.ManagementService;
import org.camunda.bpm.engine.RuntimeService;
import org.camunda.bpm.engine.TaskService;
import org.camunda.bpm.engine.runtime.Job;
import org.camunda.bpm.engine.runtime.ProcessInstance;
import org.camunda.bpm.engine.task.Task;
import org.asura.camunda.testsupport.AbstractCamundaIT;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 请假流程端到端测试。
 *
 * 说明：关闭 job executor，异步任务由测试显式触发，避免等待导致的偶发失败。
 */
@SpringBootTest(properties = "camunda.bpm.job-execution.enabled=false")
@ActiveProfiles("dev")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class LeaveApprovalFlowIT extends AbstractCamundaIT {

    @Autowired
    private LeaveRequestService leaveRequestService;
    @Autowired
    private WorkflowTaskService workflowTaskService;
    @Autowired
    private HistoryQueryService historyQueryService;
    @Autowired
    private TaskService taskService;
    @Autowired
    private RuntimeService runtimeService;
    @Autowired
    private ManagementService managementService;

    @Test
    @DisplayName("请假 2 天：经理审批通过后流程结束，业务单据置为 APPROVED")
    void shortLeaveApprovedByManager() {
        String businessKey = newKey();
        LeaveRequestService.SubmitResult result = submit(businessKey, 2);

        completeByAssignee(result.processInstanceId(), "submit-task", "alice", Map.of());
        completeCandidates(result.processInstanceId(), "manager-approve", Map.of("approved", true));

        executePendingJobs(result.processInstanceId());

        assertThat(runtimeService.createProcessInstanceQuery()
                .processInstanceId(result.processInstanceId()).count()).isZero();
        LeaveRequest request = leaveRequestService.getByBusinessKey(businessKey);
        assertThat(request.getStatus()).isEqualTo("APPROVED");
    }

    @Test
    @DisplayName("请假 5 天：经理通过后还需总监审批")
    void longLeaveNeedsDirector() {
        String businessKey = newKey();
        LeaveRequestService.SubmitResult result = submit(businessKey, 5);

        completeByAssignee(result.processInstanceId(), "submit-task", "alice", Map.of());
        completeCandidates(result.processInstanceId(), "manager-approve", Map.of("approved", true));

        assertThat(findTask(result.processInstanceId(), "director-approve")).isNotNull();

        completeCandidates(result.processInstanceId(), "director-approve", Map.of("approved", true));
        executePendingJobs(result.processInstanceId());

        assertThat(leaveRequestService.getByBusinessKey(businessKey).getStatus()).isEqualTo("APPROVED");
        assertThat(historyQueryService.activities(result.processInstanceId()))
                .extracting(view -> view.activityId())
                .contains("manager-approve", "director-approve");
    }

    @Test
    @DisplayName("经理驳回：直接结束，业务单据置为 REJECTED")
    void rejectedAtManager() {
        String businessKey = newKey();
        LeaveRequestService.SubmitResult result = submit(businessKey, 3);

        completeByAssignee(result.processInstanceId(), "submit-task", "alice", Map.of());
        completeCandidates(result.processInstanceId(), "manager-approve", Map.of("approved", false));

        assertThat(leaveRequestService.getByBusinessKey(businessKey).getStatus()).isEqualTo("REJECTED");
        assertThat(findTask(result.processInstanceId(), "director-approve")).isNull();
    }

    @Test
    @DisplayName("通知下游失败：BpmnError 落到错误边界，流程正常收尾而不是卡在作业重试")
    void notifyFailureHandledByBoundaryError() {
        String businessKey = newKey();
        LeaveRequestService.SubmitResult result = submit(businessKey, 2);

        completeByAssignee(result.processInstanceId(), "submit-task", "alice", Map.of());
        runtimeService.setVariable(result.processInstanceId(), "notifyFail", true);
        completeCandidates(result.processInstanceId(), "manager-approve", Map.of("approved", true));

        executePendingJobs(result.processInstanceId());

        assertThat(runtimeService.createProcessInstanceQuery()
                .processInstanceId(result.processInstanceId()).count()).isZero();
        assertThat(historyQueryService.activities(result.processInstanceId()))
                .extracting(view -> view.activityId())
                .contains("error-notify");
        assertThat(leaveRequestService.getByBusinessKey(businessKey).getStatus()).isEqualTo("APPROVED");
    }

    @Test
    @DisplayName("重复提交同一 businessKey：幂等返回首个流程实例，不重复启动")
    void submitIsIdempotent() {
        String businessKey = newKey();
        LeaveRequestService.SubmitResult first = submit(businessKey, 1);
        LeaveRequestService.SubmitResult second = submit(businessKey, 1);

        assertThat(second.idempotent()).isTrue();
        assertThat(second.processInstanceId()).isEqualTo(first.processInstanceId());
        assertThat(runtimeService.createProcessInstanceQuery()
                .processInstanceBusinessKey(businessKey).count()).isEqualTo(1);
    }

    private LeaveRequestService.SubmitResult submit(String businessKey, int days) {
        return leaveRequestService.submit(new LeaveRequestService.SubmitCommand(
                businessKey, "alice", days, "家里有事"));
    }

    private String newKey() {
        return "LEAVE-" + UUID.randomUUID();
    }

    private Task findTask(String instanceId, String taskDefinitionKey) {
        return taskService.createTaskQuery()
                .processInstanceId(instanceId)
                .taskDefinitionKey(taskDefinitionKey)
                .singleResult();
    }

    private void completeByAssignee(String instanceId, String taskDefinitionKey, String assignee,
                                    Map<String, Object> variables) {
        Task task = findTask(instanceId, taskDefinitionKey);
        assertThat(task).as("任务 %s 应存在", taskDefinitionKey).isNotNull();
        assertThat(task.getAssignee()).isEqualTo(assignee);
        workflowTaskService.complete(task.getId(), new CompleteTaskRequest(variables, "同意"));
    }

    private void completeCandidates(String instanceId, String taskDefinitionKey, Map<String, Object> variables) {
        Task task = findTask(instanceId, taskDefinitionKey);
        assertThat(task).as("任务 %s 应存在", taskDefinitionKey).isNotNull();
        workflowTaskService.claim(task.getId(), "manager01");
        workflowTaskService.complete(task.getId(), new CompleteTaskRequest(variables, "同意"));
    }

    /** 异步 serviceTask 的作业在测试里手动执行 */
    private void executePendingJobs(String instanceId) {
        List<Job> jobs = managementService.createJobQuery().processInstanceId(instanceId).list();
        jobs.forEach(job -> managementService.executeJob(job.getId()));
        assertThat(managementService.createJobQuery().processInstanceId(instanceId).count()).isZero();
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        register(registry);
    }
}
