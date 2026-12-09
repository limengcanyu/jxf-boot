package org.asura.webflux.web.dto;

public record StreamStatsResponse(
        int activeSubscribers,
        long totalSubscriptions,
        long closedSubscriptions,
        long dropped,
        int bufferSize) {
}
