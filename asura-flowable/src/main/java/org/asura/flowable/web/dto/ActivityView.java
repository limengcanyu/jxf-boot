package org.asura.flowable.web.dto;

import java.time.Instant;

/**
 * 历史节点视图，用于还原流程走过的每一步。
 */
public record ActivityView(
        String activityId,
        String activityName,
        String activityType,
        String assignee,
        Instant startTime,
        Instant endTime,
        Long durationInMillis) {
}
