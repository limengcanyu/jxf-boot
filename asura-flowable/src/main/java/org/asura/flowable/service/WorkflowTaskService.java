package org.asura.flowable.service;

import org.asura.flowable.converter.WorkflowViewConverter;
import org.asura.flowable.domain.TaskAction;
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
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 待办任务：查询、签收、审批。
 */
@Service
public class WorkflowTaskService {

    /** 审批结果变量名，必须与 BPMN 网关里的条件表达式一致。 */
    private static final String VARIABLE_APPROVED = "approved";

    private final TaskService taskService;
    private final WorkflowViewConverter converter;

    public WorkflowTaskService(TaskService taskService, WorkflowViewConverter converter) {
        this.taskService = taskService;
        this.converter = converter;
    }

    public PageResult<TaskView> query(TaskQueryRequest request, int page, int size) {
        PageResult.requireValid(page, size);

        TaskQuery query = taskService.createTaskQuery();
        if (request != null) {
            if (StringUtils.hasText(request.taskName())) {
                query.taskNameLike("%" + request.taskName() + "%");
            }
            if (StringUtils.hasText(request.taskKey())) {
                query.taskDefinitionKey(request.taskKey());
            }
            if (StringUtils.hasText(request.processInstanceId())) {
                query.processInstanceId(request.processInstanceId());
            }
            if (StringUtils.hasText(request.processDefinitionKey())) {
                query.processDefinitionKey(request.processDefinitionKey());
            }
            if (StringUtils.hasText(request.businessKey())) {
                query.processInstanceBusinessKey(request.businessKey());
            }
            if (StringUtils.hasText(request.assignee())) {
                query.taskAssignee(request.assignee());
            }
            if (StringUtils.hasText(request.candidateUser())) {
                query.taskCandidateUser(request.candidateUser());
            }
            if (StringUtils.hasText(request.candidateGroup())) {
                query.taskCandidateGroup(request.candidateGroup());
            }
            if (request.claimed() != null) {
                if (request.claimed()) {
                    query.taskAssigned();
                } else {
                    query.taskUnassigned();
                }
            }
        }

        long total = query.count();
        List<TaskView> content = query.orderByTaskCreateTime().desc()
                .listPage(PageResult.offset(page, size), size)
                .stream()
                .map(converter::toView)
                .toList();
        return PageResult.of(content, total, page, size);
    }

    public TaskView get(String taskId) {
        return converter.toView(requireTask(taskId));
    }

    public Map<String, Object> getVariables(String taskId) {
        requireTask(taskId);
        return taskService.getVariables(taskId);
    }

    public void claim(String taskId, String assignee) {
        if (!StringUtils.hasText(assignee)) {
            throw new InvalidRequestException("assignee 不能为空");
        }
        requireTask(taskId);
        try {
            taskService.claim(taskId, assignee);
        } catch (FlowableTaskAlreadyClaimedException e) {
            // 已被别人签走时 Flowable 抛的正是这个子类，是并发冲突不是服务错误。
            throw new WorkflowException("TASK_ALREADY_CLAIMED", HttpStatus.CONFLICT,
                    "任务已被签收: " + taskId, e);
        } catch (FlowableObjectNotFoundException e) {
            throw new TaskNotFoundException(taskId);
        } catch (FlowableException e) {
            // 实例挂起等其它引擎拒绝：不能套"已被签收"的文案，否则用户会以为换个人重签就行。
            throw new WorkflowException("TASK_NOT_OPERABLE", HttpStatus.CONFLICT,
                    "任务当前不能签收: " + taskId + "（" + e.getMessage() + "）", e);
        }
    }

    public void unclaim(String taskId) {
        requireTask(taskId);
        runOnTask(taskId, () -> taskService.unclaim(taskId),
                "TASK_NOT_OPERABLE", "任务当前不能取消签收: " + taskId);
    }

    /**
     * 完成审批。action 决定写入的 approved 变量（BPMN 网关按它分支），
     * 意见进 Flowable 的 comment 表，历史查询能看到是谁、什么时候、为什么这么批。
     *
     * <p>写意见和完成任务必须在同一个事务里：Flowable 的每个命令默认各自成事务，
     * 不加事务时任务已完成但评论写失败（或反之）会留下半截数据。
     * 被委派（PENDING）的任务 Flowable 不允许 complete，只能先 resolve 交回委派人。
     */
    @Transactional
    public void complete(String taskId, CompleteTaskRequest request) {
        Task task = requireTask(taskId);
        if (task.getDelegationState() == DelegationState.PENDING) {
            throw new WorkflowException("TASK_DELEGATED", HttpStatus.CONFLICT,
                    "任务已委派给 " + task.getAssignee() + "，需先由被委派人处理（resolve）: " + taskId);
        }
        TaskAction action = TaskAction.fromCode(request.action())
                .orElseThrow(() -> new InvalidRequestException(
                        "不支持的动作: " + request.action() + "，只接受 approve 或 reject"));

        Map<String, Object> variables = new LinkedHashMap<>();
        if (request.variables() != null) {
            variables.putAll(request.variables());
        }
        variables.put(VARIABLE_APPROVED, action.isApproved());

        String comment = request.comment();
        runOnTask(taskId, () -> {
            if (StringUtils.hasText(comment)) {
                taskService.addComment(taskId, task.getProcessInstanceId(), comment);
            }
            taskService.complete(taskId, variables);
        }, "TASK_NOT_OPERABLE", "任务当前不能完成（流程可能已挂起或已被处理）: " + taskId);
    }

    @Transactional
    public void delegate(String taskId, String assignee, String comment) {
        if (!StringUtils.hasText(assignee)) {
            throw new InvalidRequestException("assignee 不能为空");
        }
        Task task = requireTask(taskId);
        runOnTask(taskId, () -> {
            taskService.delegateTask(taskId, assignee);
            if (StringUtils.hasText(comment)) {
                taskService.addComment(taskId, task.getProcessInstanceId(), "委派: " + comment);
            }
        }, "TASK_NOT_OPERABLE", "任务当前不能委派: " + taskId);
    }

    /**
     * 被委派人把任务交回委派人（Flowable 里委派中 PENDING 的任务不能 complete，只能 resolve）。
     * 交回后 assignee 恢复为委派人（owner），再由委派人继续审批或再委派。
     */
    @Transactional
    public void resolve(String taskId, String comment) {
        Task task = requireTask(taskId);
        if (task.getDelegationState() != DelegationState.PENDING) {
            throw new WorkflowException("TASK_NOT_DELEGATED", HttpStatus.CONFLICT,
                    "任务当前不在委派中，不能交回: " + taskId);
        }
        runOnTask(taskId, () -> {
            taskService.resolveTask(taskId);
            if (StringUtils.hasText(comment)) {
                taskService.addComment(taskId, task.getProcessInstanceId(), "委派处理: " + comment);
            }
        }, "TASK_NOT_OPERABLE", "任务当前不能交回（流程可能已挂起或已被处理）: " + taskId);
    }

    public void assign(String taskId, String assignee) {
        if (!StringUtils.hasText(assignee)) {
            throw new InvalidRequestException("assignee 不能为空");
        }
        requireTask(taskId);
        runOnTask(taskId, () -> taskService.setAssignee(taskId, assignee),
                "TASK_NOT_OPERABLE", "任务当前不能改派: " + taskId);
    }

    /**
     * 在任务上执行一次引擎动作，把并发/状态类异常翻译成业务错误。
     *
     * <p>{@code requireTask} 与真正的引擎调用之间不是原子的：查到了任务，但另一请求在毫秒之间把它
     * 办完/删掉，引擎就抛 {@code FlowableObjectNotFoundException}。这既不是"服务内部错误"也不能当
     * "已被签收"报 409，得照样回 404。实例被挂起时 {@code complete} 抛的 {@code FlowableException}
     * 则是状态冲突，回 409。
     */
    private void runOnTask(String taskId, Runnable action, String conflictCode, String conflictMessage) {
        try {
            action.run();
        } catch (FlowableObjectNotFoundException e) {
            throw new TaskNotFoundException(taskId);
        } catch (FlowableException e) {
            throw new WorkflowException(conflictCode, HttpStatus.CONFLICT,
                    conflictMessage + "（" + e.getMessage() + "）", e);
        }
    }

    private Task requireTask(String taskId) {
        Task task = taskService.createTaskQuery()
                .taskId(taskId)
                .singleResult();
        if (task == null) {
            throw new TaskNotFoundException(taskId);
        }
        return task;
    }
}