package org.asura.flowable.converter;

import org.asura.flowable.domain.ProcessStatus;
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
import org.flowable.engine.history.HistoricProcessInstance;
import org.flowable.engine.repository.Deployment;
import org.flowable.engine.repository.ProcessDefinition;
import org.flowable.engine.runtime.ProcessInstance;
import org.flowable.identitylink.api.IdentityLink;
import org.flowable.task.api.Task;
import org.flowable.task.api.history.HistoricTaskInstance;
import org.flowable.variable.api.history.HistoricVariableInstance;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 把 Flowable 的引擎对象转成对外视图。
 *
 * <p>视图里需要的流程定义名、候选组这类信息引擎对象本身不带，需要回查一次；
 * 查询都收在这里，业务 service 里就不会到处出现 {@code createXxxQuery()}。
 *
 * <p>注意任务列表是"每个任务回查一次候选组"（N+1），单页上限 100 条可以接受；
 * 真要展示上万条待办，改成一次查 identity link 再按 taskId 分组。
 */
@Component
public class WorkflowViewConverter {

    private final RepositoryService repositoryService;
    private final RuntimeService runtimeService;
    private final TaskService taskService;
    private final HistoryService historyService;

    public WorkflowViewConverter(RepositoryService repositoryService,
                                 RuntimeService runtimeService,
                                 TaskService taskService,
                                 HistoryService historyService) {
        this.repositoryService = repositoryService;
        this.runtimeService = runtimeService;
        this.taskService = taskService;
        this.historyService = historyService;
    }

    public ProcessInstanceView toView(ProcessInstance instance) {
        ProcessDefinition definition = findDefinition(instance.getProcessDefinitionId());
        ProcessStatus status = instance.isSuspended() ? ProcessStatus.SUSPENDED : ProcessStatus.RUNNING;
        return new ProcessInstanceView(
                instance.getId(),
                instance.getProcessDefinitionId(),
                instance.getProcessDefinitionKey(),
                definition == null ? null : definition.getName(),
                instance.getBusinessKey(),
                status.getCode(),
                status.getDescription(),
                (String) runtimeService.getVariable(instance.getId(), "initiator"),
                runtimeService.getVariables(instance.getId()),
                toInstant(instance.getStartTime()),
                null,
                null);
    }

    public ProcessInstanceView toView(HistoricProcessInstance instance) {
        ProcessStatus status = toStatus(instance.getState());
        return new ProcessInstanceView(
                instance.getId(),
                instance.getProcessDefinitionId(),
                instance.getProcessDefinitionKey(),
                instance.getProcessDefinitionName(),
                instance.getBusinessKey(),
                status.getCode(),
                status.getDescription(),
                (String) historicVariable(instance.getId(), "initiator"),
                historicVariables(instance.getId()),
                toInstant(instance.getStartTime()),
                toInstant(instance.getEndTime()),
                instance.getDeleteReason());
    }

    public TaskView toView(Task task) {
        ProcessDefinition definition = findDefinition(task.getProcessDefinitionId());
        List<String> candidateUsers = new ArrayList<>();
        List<String> candidateGroups = new ArrayList<>();
        for (IdentityLink link : taskService.getIdentityLinksForTask(task.getId())) {
            if (!"candidate".equals(link.getType())) {
                continue;
            }
            if (link.getUserId() != null) {
                candidateUsers.add(link.getUserId());
            }
            if (link.getGroupId() != null) {
                candidateGroups.add(link.getGroupId());
            }
        }
        return new TaskView(
                task.getId(),
                task.getName(),
                task.getTaskDefinitionKey(),
                task.getDescription(),
                task.getProcessInstanceId(),
                definition == null ? null : definition.getKey(),
                definition == null ? null : definition.getName(),
                businessKeyOf(task.getProcessInstanceId()),
                task.getAssignee(),
                candidateUsers,
                candidateGroups,
                toInstant(task.getCreateTime()),
                toInstant(task.getDueDate()),
                task.getPriority());
    }

    public ProcessDefinitionView toView(ProcessDefinition definition) {
        Deployment deployment = repositoryService.createDeploymentQuery()
                .deploymentId(definition.getDeploymentId())
                .singleResult();
        return new ProcessDefinitionView(
                definition.getId(),
                definition.getKey(),
                definition.getName(),
                definition.getVersion(),
                definition.getDescription(),
                definition.getDeploymentId(),
                definition.getResourceName(),
                definition.isSuspended(),
                deployment == null ? null : toInstant(deployment.getDeploymentTime()));
    }

    public TaskHistoryView toHistoryView(HistoricTaskInstance task, String comment) {
        return new TaskHistoryView(
                task.getId(),
                task.getName(),
                task.getTaskDefinitionKey(),
                task.getAssignee(),
                toInstant(task.getCreateTime()),
                toInstant(task.getEndTime()),
                task.getDurationInMillis(),
                comment);
    }

    public ActivityView toActivityView(HistoricActivityInstance activity) {
        return new ActivityView(
                activity.getActivityId(),
                activity.getActivityName(),
                activity.getActivityType(),
                activity.getAssignee(),
                toInstant(activity.getStartTime()),
                toInstant(activity.getEndTime()),
                activity.getDurationInMillis());
    }

    /**
     * 任务可能挂在运行中的实例上，也可能实例刚结束、待办列表还没刷新。
     * 两种都要能取到 businessKey，否则列表里业务单号那一列是空的。
     */
    public String businessKeyOf(String processInstanceId) {
        ProcessInstance instance = runtimeService.createProcessInstanceQuery()
                .processInstanceId(processInstanceId)
                .singleResult();
        if (instance != null) {
            return instance.getBusinessKey();
        }
        HistoricProcessInstance historic = historyService.createHistoricProcessInstanceQuery()
                .processInstanceId(processInstanceId)
                .singleResult();
        return historic == null ? null : historic.getBusinessKey();
    }

    private ProcessDefinition findDefinition(String processDefinitionId) {
        if (processDefinitionId == null) {
            return null;
        }
        return repositoryService.createProcessDefinitionQuery()
                .processDefinitionId(processDefinitionId)
                .singleResult();
    }

    private Object historicVariable(String processInstanceId, String name) {
        HistoricVariableInstance variable = historyService.createHistoricVariableInstanceQuery()
                .processInstanceId(processInstanceId)
                .variableName(name)
                .singleResult();
        return variable == null ? null : variable.getValue();
    }

    private Map<String, Object> historicVariables(String processInstanceId) {
        Map<String, Object> variables = new LinkedHashMap<>();
        for (HistoricVariableInstance variable : historyService.createHistoricVariableInstanceQuery()
                .processInstanceId(processInstanceId)
                .list()) {
            variables.put(variable.getVariableName(), variable.getValue());
        }
        return variables;
    }

    /**
     * Flowable 的实例状态是字符串，实际取值是小写的 {@code active / suspended / completed /
     * cancelled}（数据库里就是这么存的；人工 delete 之后是 cancelled，不是 terminated）。
     * 直接拿大写去 switch 永远匹配不上，全落到 default 变成"运行中"。这里统一转大写再判。
     */
    private ProcessStatus toStatus(String state) {
        if (state == null) {
            return ProcessStatus.RUNNING;
        }
        return switch (state.toUpperCase(Locale.ROOT)) {
            case "COMPLETED" -> ProcessStatus.COMPLETED;
            case "SUSPENDED" -> ProcessStatus.SUSPENDED;
            case "CANCELLED", "EXTERNALLY_TERMINATED", "INTERNALLY_TERMINATED" -> ProcessStatus.TERMINATED;
            default -> ProcessStatus.RUNNING;
        };
    }

    private Instant toInstant(Date date) {
        return date == null ? null : date.toInstant();
    }
}