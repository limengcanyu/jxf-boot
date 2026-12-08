package org.asura.flowable.service;

import org.asura.flowable.converter.WorkflowViewConverter;
import org.asura.flowable.service.exception.ProcessInstanceNotFoundException;
import org.asura.flowable.web.dto.ActivityView;
import org.asura.flowable.web.dto.TaskHistoryView;
import org.flowable.engine.HistoryService;
import org.flowable.engine.TaskService;
import org.flowable.engine.history.HistoricActivityInstance;
import org.flowable.engine.history.HistoricProcessInstance;
import org.flowable.engine.task.Comment;
import org.flowable.task.api.history.HistoricTaskInstance;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 流程历史：已办任务和走过的节点。
 *
 * <p>审批意见存在 comment 表里，第一次实现时用 HistoricDetail 去捞，捞出来永远是空——
 * 意见要用 {@link TaskService#getProcessInstanceComments(String)} 按流程实例查。
 */
@Service
public class ProcessHistoryService {

    private final HistoryService historyService;
    private final TaskService taskService;
    private final WorkflowViewConverter converter;

    public ProcessHistoryService(HistoryService historyService,
                                 TaskService taskService,
                                 WorkflowViewConverter converter) {
        this.historyService = historyService;
        this.taskService = taskService;
        this.converter = converter;
    }

    public List<TaskHistoryView> tasks(String processInstanceId) {
        requireInstance(processInstanceId);
        Map<String, String> comments = commentsByTask(processInstanceId);

        return historyService.createHistoricTaskInstanceQuery()
                .processInstanceId(processInstanceId)
                .orderByHistoricTaskInstanceStartTime().asc()
                .list()
                .stream()
                .map(task -> converter.toHistoryView(task, comments.get(task.getId())))
                .toList();
    }

    public List<ActivityView> activities(String processInstanceId) {
        requireInstance(processInstanceId);
        return historyService.createHistoricActivityInstanceQuery()
                .processInstanceId(processInstanceId)
                .orderByHistoricActivityInstanceStartTime().asc()
                .list()
                .stream()
                .map(converter::toActivityView)
                .toList();
    }

    /**
     * 一次查出实例下所有意见，避免按任务逐个查（N+1）。同一任务有多条意见时取最后一条。
     */
    private Map<String, String> commentsByTask(String processInstanceId) {
        Map<String, String> comments = new HashMap<>();
        for (Comment comment : taskService.getProcessInstanceComments(processInstanceId)) {
            if (comment.getTaskId() != null) {
                comments.put(comment.getTaskId(), comment.getFullMessage());
            }
        }
        return comments;
    }

    private void requireInstance(String processInstanceId) {
        HistoricProcessInstance instance = historyService.createHistoricProcessInstanceQuery()
                .processInstanceId(processInstanceId)
                .singleResult();
        if (instance == null) {
            throw new ProcessInstanceNotFoundException(processInstanceId);
        }
    }
}