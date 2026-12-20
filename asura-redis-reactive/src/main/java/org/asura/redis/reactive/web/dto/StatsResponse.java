package org.asura.redis.reactive.web.dto;

import org.asura.redis.reactive.domain.SessionStats;

public record StatsResponse(long sessionCount, long rankingSize, long ttlSeconds, long corruptSessionReads) {

    public static StatsResponse of(SessionStats stats) {
        return new StatsResponse(stats.sessionCount(), stats.rankingSize(), stats.ttlSeconds(),
                stats.corruptSessionReads());
    }
}
