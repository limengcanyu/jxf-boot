package org.asura.flowable.web.dto;

import java.time.Instant;

/**
 * 已办任务视图。
 *
 * @param comment 审批意见，没有则返回 null
 */
public record TaskHistoryView(
        String taskId,
        String taskName,
        String taskKey,
        String assignee,
        Instant startTime,
        Instant endTime,
        Long durationInMillis,
        String comment) {
}
