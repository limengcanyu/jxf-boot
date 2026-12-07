package org.asura.camunda.process;

import org.asura.camunda.api.dto.ActivityView;
import org.asura.camunda.api.dto.HistoricTaskView;
import org.asura.camunda.common.exception.BizException;
import org.asura.camunda.common.ErrorCode;
import org.camunda.bpm.engine.HistoryService;
import org.camunda.bpm.engine.history.HistoricActivityInstance;
import org.camunda.bpm.engine.history.HistoricProcessInstance;
import org.camunda.bpm.engine.history.HistoricTaskInstance;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 历史与轨迹查询。history-level=full 时才能拿到变量级明细；
 * 生产上按需清理（historyTimeToLive），否则历史表会无限膨胀。
 */
@Service
public class HistoryQueryService {

    private final HistoryService historyService;

    public HistoryQueryService(HistoryService historyService) {
        this.historyService = historyService;
    }

    public List<ActivityView> activities(String instanceId) {
        requireHistoricInstance(instanceId);
        List<HistoricActivityInstance> activities = historyService.createHistoricActivityInstanceQuery()
                .processInstanceId(instanceId)
                .orderByHistoricActivityInstanceStartTime().asc()
                .list();
        return activities.stream().map(a -> new ActivityView(a.getActivityId(), a.getActivityName(),
                a.getActivityType(), a.getAssignee(),
                a.getStartTime() == null ? null : a.getStartTime().toInstant(),
                a.getEndTime() == null ? null : a.getEndTime().toInstant(),
                a.getDurationInMillis(), a.isCanceled())).toList();
    }

    public List<HistoricTaskView> tasks(String instanceId) {
        requireHistoricInstance(instanceId);
        List<HistoricTaskInstance> tasks = historyService.createHistoricTaskInstanceQuery()
                .processInstanceId(instanceId)
                .orderByHistoricActivityInstanceStartTime().asc()
                .list();
        return tasks.stream().map(t -> new HistoricTaskView(t.getId(), t.getTaskDefinitionKey(), t.getName(),
                t.getAssignee(),
                t.getStartTime() == null ? null : t.getStartTime().toInstant(),
                t.getEndTime() == null ? null : t.getEndTime().toInstant(),
                t.getDurationInMillis(), t.getDeleteReason())).toList();
    }

    /**
     * 平均处理时长（毫秒），用于报表/看板；只统计已结束实例。
     */
    public double averageDurationMillis(String definitionKey, int sampleSize) {
        List<HistoricProcessInstance> finished = historyService.createHistoricProcessInstanceQuery()
                .processDefinitionKey(definitionKey)
                .finished()
                .orderByProcessInstanceEndTime().desc()
                .listPage(0, sampleSize);
        if (finished.isEmpty()) {
            return 0;
        }
        long total = finished.stream()
                .filter(i -> i.getDurationInMillis() != null)
                .mapToLong(HistoricProcessInstance::getDurationInMillis)
                .sum();
        long counted = finished.stream().filter(i -> i.getDurationInMillis() != null).count();
        return counted == 0 ? 0 : (double) total / counted;
    }

    public long averageDurationSeconds(String definitionKey, int sampleSize) {
        return TimeUnit.MILLISECONDS.toSeconds((long) averageDurationMillis(definitionKey, sampleSize));
    }

    private void requireHistoricInstance(String instanceId) {
        HistoricProcessInstance instance = historyService.createHistoricProcessInstanceQuery()
                .processInstanceId(instanceId).singleResult();
        if (instance == null) {
            throw new BizException(ErrorCode.INSTANCE_NOT_FOUND, instanceId);
        }
    }
}
