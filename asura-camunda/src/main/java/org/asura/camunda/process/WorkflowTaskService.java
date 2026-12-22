package org.asura.camunda.process;

import org.asura.camunda.dto.CompleteTaskRequest;
import org.asura.camunda.dto.TaskView;
import org.asura.camunda.exception.BizException;
import org.asura.camunda.ErrorCode;
import org.asura.camunda.dto.PageResult;
import org.camunda.bpm.engine.IdentityService;
import org.camunda.bpm.engine.RepositoryService;
import org.camunda.bpm.engine.RuntimeService;
import org.camunda.bpm.engine.TaskService;
import org.camunda.bpm.engine.repository.ProcessDefinition;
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

    /**
     * 引擎表 {@code ACT_RU_TASK.ASSIGNEE_} 是 varchar(255)，超长时 Camunda 把 SQL 直接打到 MySQL，
     * 抛 {@code Data too long for column 'ASSIGNEE_'}，被兜底成 500「流程引擎处理失败」。
     */
    private static final int MAX_USER_ID_LENGTH = 255;

    private final TaskService taskService;
    private final RuntimeService runtimeService;
    private final IdentityService identityService;
    private final RepositoryService repositoryService;

    public WorkflowTaskService(TaskService taskService, RuntimeService runtimeService, IdentityService identityService,
                               RepositoryService repositoryService) {
        this.taskService = taskService;
        this.runtimeService = runtimeService;
        this.identityService = identityService;
        this.repositoryService = repositoryService;
    }

    public PageResult<TaskView> page(String assignee, String candidateUser, String candidateGroup,
                                     String processDefinitionKey, String processInstanceId, int page, int size) {
        TaskQuery query = taskService.createTaskQuery();
        if (assignee != null && !assignee.isBlank()) {
            query.taskAssignee(assignee.trim());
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
        Map<String, String> definitionKeys = resolveDefinitionKeys(tasks);
        return PageResult.of(tasks, total, page, size,
                task -> toView(task, businessKeys.get(task.getProcessInstanceId()),
                        definitionKeys.get(task.getProcessDefinitionId())));
    }

    public Map<String, Object> variables(String taskId) {
        requireTask(taskId);
        return taskService.getVariables(taskId);
    }

    /**
     * 签收任务。
     *
     * <p>三点容易踩的：
     * <ul>
     *   <li>引擎把 assignee 原样写进 {@code varchar(255)} 的 {@code ASSIGNEE_}，空串或超长都会留下坏数据
     *       （空串让任务变成"签收了但没人"，之后再没人 claim 得动），所以先 {@code requireUserId}。</li>
     *   <li>已签收判定要跳过空白：历史脏数据里的 {@code ''} 不能把任务永远锁死。</li>
     *   <li>前后空白必须去掉，否则 {@code " liu "} 与 {@code "liu"} 成了两个人，签收人查不到自己的待办。</li>
     * </ul>
     */
    @Transactional
    public void claim(String taskId, String userId) {
        String who = requireUserId(userId);
        Task task = requireTask(taskId);
        String current = task.getAssignee();
        if (current != null && !current.isBlank() && !current.trim().equals(who)) {
            throw new BizException(ErrorCode.TASK_STATE_CONFLICT, "任务已被 " + current.trim() + " 签收");
        }
        taskService.claim(taskId, who);
        log.info("任务已签收 task={} user={}", taskId, who);
    }

    @Transactional
    public void unclaim(String taskId) {
        requireTask(taskId);
        taskService.setAssignee(taskId, null);
        log.info("任务已释放 task={}", taskId);
    }

    @Transactional
    public void delegate(String taskId, String userId) {
        String who = requireUserId(userId);
        requireTask(taskId);
        taskService.delegateTask(taskId, who);
        log.info("任务已委派 task={} to={}", taskId, who);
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

    /**
     * 校验并规范化办理人标识：去空白、非空、不超列宽。
     *
     * <p>三种入参都会在引擎里留下坏数据：空串把任务签给"没人"，超长在 MySQL 抛
     * {@code Data too long}，前后空白让同一个人变成两个。都在调引擎前拦成 400。
     */
    private static String requireUserId(String userId) {
        // userId 来自 @RequestParam（required=true），Controller 层保证非 null，这里只需判空白
        if (userId.isBlank()) {
            throw new BizException(ErrorCode.INVALID_ARGUMENT, "userId 不能为空");
        }
        String trimmed = userId.trim();
        if (trimmed.length() > MAX_USER_ID_LENGTH) {
            throw new BizException(ErrorCode.INVALID_ARGUMENT,
                    "userId 长度不能超过 " + MAX_USER_ID_LENGTH + "，当前 " + trimmed.length());
        }
        return trimmed;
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

    /**
     * 批量取流程定义 key，避免逐条查询。
     *
     * <p>任务对象上只有 {@code processDefinitionId}（形如 {@code leaveApproval:3:0f7c1a}），
     * 不是 key。早先直接把它塞进 {@link TaskView#processDefinitionKey()}，
     * 接口返回的"key"带着版本号和主键，调用方拿它去查定义、做过滤都命中不了。
     */
    private Map<String, String> resolveDefinitionKeys(List<Task> tasks) {
        Set<String> definitionIds = tasks.stream()
                .map(Task::getProcessDefinitionId)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());
        if (definitionIds.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, String> result = new HashMap<>();
        for (ProcessDefinition definition : repositoryService.createProcessDefinitionQuery()
                .processDefinitionIdIn(definitionIds.toArray(String[]::new)).list()) {
            result.put(definition.getId(), definition.getKey());
        }
        return result;
    }

    private TaskView toView(Task task, String businessKey, String definitionKey) {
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
                task.getPriority(), task.getProcessInstanceId(), definitionKey,
                businessKey);
    }
}
