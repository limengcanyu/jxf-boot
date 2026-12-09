package org.asura.redis.reactive.web.dto;

import org.asura.redis.reactive.domain.RankingEntry;

public record RankingEntryResponse(long rank, String userId, double score) {

    public static RankingEntryResponse of(RankingEntry entry) {
        return new RankingEntryResponse(entry.rank(), entry.userId(), entry.score());
    }
}
