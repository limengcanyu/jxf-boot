package org.asura.schedule.web.dto;

import java.time.Instant;

/**
 * 手动触发已受理。
 */
public record TriggeredView(String jobName, Instant triggeredAt) {
}