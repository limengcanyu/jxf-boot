package org.asura.camunda.process;

import org.asura.camunda.api.dto.CompleteTaskRequest;
import org.asura.camunda.api.dto.TaskView;
import org.asura.camunda.common.exception.BizException;
import org.asura.camunda.common.ErrorCode;
import org.asura.camunda.common.PageResult;
import org.camunda.bpm.engine.IdentityService;
import org.camunda.bpm.engine.RuntimeService;
import org.camunda.bpm.engine.TaskService;
import org.camunda.bpm.engine.runtime.ProcessInstance;
import org.camunda.bpm.engine.task.IdentityLink;
import org.camunda.bpm.engine.task.Task;
import org.camunda.bpm.engine.task.TaskQuery;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 待办任务服务：查询、签收、委派、完成。
 *
 * 生产要点：
 * 1. 所有查询必须带用户/流程维度，禁止无条件 list 全表；
 * 2. 完成任务前校验任务状态，状态冲突返回 409 而不是 500；
 * 3. 审批意见写引擎 comment，和任务历史一起持久化，满足审计要求。
 */
@Service
public class WorkflowTaskService {

    private static final Logger log = LoggerFactory.getLogger(WorkflowTaskService.class);

    private final TaskService taskService;
    private final RuntimeService runtimeService;
    private final IdentityService identityService;

    public WorkflowTaskService(TaskService taskService, RuntimeService runtimeService, IdentityService identityService) {
        this.taskService = taskService;
        this.runtimeService = runtimeService;
        this.identityService = identityService;
    }

    public PageResult<TaskView> page(String assignee, String candidateUser, String candidateGroup,
                                     String processDefinitionKey, String processInstanceId, int page, int size) {
        TaskQuery query = taskService.createTaskQuery();
        if (assignee != null && !assignee.isBlank()) {
            query.taskAssignee(assignee);
        }
        if (candidateUser != null && !candidateUser.isBlank()) {
            query.taskCandidateUser(candidateUser);
        }
        if (candidateGroup != null && !candidateGroup.isBlank()) {
            query.taskCandidateGroup(candidateGroup);
        }
        if (processDefinitionKey != null && !processDefinitionKey.isBlank()) {
            query.processDefinitionKey(processDefinitionKey);
        }
        if (processInstanceId != null && !processInstanceId.isBlank()) {
            query.processInstanceId(processInstanceId);
        }
        long total = query.count();
        List<Task> tasks = query.orderByTaskCreateTime().desc()
                .listPage(ProcessDefinitionService.offset(page, size), size);
        Map<String, String> businessKeys = resolveBusinessKeys(tasks);
        return PageResult.of(tasks, total, page, size, task -> toView(task, businessKeys.get(task.getProcessInstanceId())));
    }

    public Map<String, Object> variables(String taskId) {
        requireTask(taskId);
        return taskService.getVariables(taskId);
    }

    @Transactional
    public void claim(String taskId, String userId) {
        Task task = requireTask(taskId);
        if (task.getAssignee() != null && !task.getAssignee().equals(userId)) {
            throw new BizException(ErrorCode.TASK_STATE_CONFLICT, "任务已被 " + task.getAssignee() + " 签收");
        }
        taskService.claim(taskId, userId);
        log.info("任务已签收 task={} user={}", taskId, userId);
    }

    @Transactional
    public void unclaim(String taskId) {
        requireTask(taskId);
        taskService.setAssignee(taskId, null);
        log.info("任务已释放 task={}", taskId);
    }

    @Transactional
    public void delegate(String taskId, String userId) {
        requireTask(taskId);
        taskService.delegateTask(taskId, userId);
        log.info("任务已委派 task={} to={}", taskId, userId);
    }

    @Transactional
    public void resolve(String taskId, Map<String, Object> variables) {
        requireTask(taskId);
        taskService.resolveTask(taskId, variables == null ? Collections.emptyMap() : variables);
        log.info("委派任务已回办 task={}", taskId);
    }

    /**
     * 完成任务。变量与审批意见一起提交；引擎内部保证任务与历史的一致提交。
     */
    @Transactional
    public void complete(String taskId, CompleteTaskRequest request) {
        Task task = requireTask(taskId);
        Map<String, Object> variables = request == null || request.variables() == null
                ? Collections.emptyMap() : new HashMap<>(request.variables());

        if (request != null && request.comment() != null && !request.comment().isBlank()) {
            // 用当前操作人作为评论作者，身份来自 Camunda Identity（调用方已认证）
            String userId = identityService.getCurrentAuthentication() == null
                    ? task.getAssignee() : identityService.getCurrentAuthentication().getUserId();
            taskService.createComment(taskId, task.getProcessInstanceId(),
                    (userId == null ? "system" : userId) + ": " + request.comment());
        }
        taskService.complete(taskId, variables);
        log.info("任务已完成 task={} instance={} variables={}", taskId, task.getProcessInstanceId(), variables.keySet());
    }

    private Task requireTask(String taskId) {
        Task task = taskService.createTaskQuery().taskId(taskId).singleResult();
        if (task == null) {
            throw new BizException(ErrorCode.TASK_NOT_FOUND, taskId);
        }
        return task;
    }

    /**
     * 批量取 businessKey，避免逐条查询流程实例造成 N+1。
     */
    private Map<String, String> resolveBusinessKeys(List<Task> tasks) {
        Set<String> instanceIds = tasks.stream()
                .map(Task::getProcessInstanceId)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());
        if (instanceIds.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, String> result = new HashMap<>();
        for (ProcessInstance instance : runtimeService.createProcessInstanceQuery()
                .processInstanceIds(instanceIds).list()) {
            result.put(instance.getId(), instance.getBusinessKey());
        }
        return result;
    }

    private TaskView toView(Task task, String businessKey) {
        List<String> candidateGroups = taskService.getIdentityLinksForTask(task.getId()).stream()
                .filter(link -> "candidate".equals(link.getType()))
                .filter(link -> link.getGroupId() != null)
                .map(IdentityLink::getGroupId)
                .distinct()
                .toList();
        return new TaskView(task.getId(), task.getTaskDefinitionKey(), task.getName(), task.getAssignee(),
                task.getOwner(), candidateGroups,
                task.getCreateTime() == null ? null : task.getCreateTime().toInstant(),
                task.getDueDate() == null ? null : task.getDueDate().toInstant(),
                task.getPriority(), task.getProcessInstanceId(), task.getProcessDefinitionId(),
                businessKey);
    }
}
