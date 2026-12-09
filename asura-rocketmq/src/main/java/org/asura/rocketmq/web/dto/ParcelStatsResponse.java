package org.asura.rocketmq.web.dto;

/** 运行时计数，用于确认「消费到了几条、丢了几条」。 */
public record ParcelStatsResponse(
        int acceptedTraces,
        int skippedDuplicates,
        int skippedOutOfOrder,
        int alerts,
        int reminders,
        int publishedMessages) {
}
