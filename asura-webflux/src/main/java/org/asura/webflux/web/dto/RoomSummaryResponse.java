package org.asura.webflux.web.dto;

import org.asura.webflux.domain.RoomProfile;
import org.asura.webflux.domain.RoomSummary;

public record RoomSummaryResponse(
        String roomId,
        String name,
        double celsius,
        boolean overheating,
        long alertCount,
        String source) {

    public static RoomSummaryResponse of(RoomProfile profile, RoomSummary summary) {
        return new RoomSummaryResponse(summary.roomId(), profile.name(), summary.celsius(),
                summary.overheating(), summary.alertCount(), summary.source());
    }
}
