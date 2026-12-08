package org.asura.flowable.web.dto;

import java.time.Instant;
import java.util.List;

/**
 * 待办任务视图。
 *
 * @param candidateUsers  候选人的 userId 列表
 * @param candidateGroups 候选组的 groupId 列表
 */
public record TaskView(
        String taskId,
        String taskName,
        String taskKey,
        String description,
        String processInstanceId,
        String processDefinitionKey,
        String processDefinitionName,
        String businessKey,
        String assignee,
        List<String> candidateUsers,
        List<String> candidateGroups,
        Instant createTime,
        Instant dueDate,
        int priority) {
}
