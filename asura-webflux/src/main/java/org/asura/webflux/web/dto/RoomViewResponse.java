package org.asura.webflux.web.dto;

import org.asura.webflux.domain.RoomProfile;

public record RoomViewResponse(
        String roomId,
        String name,
        double thresholdCelsius,
        double baselineCelsius,
        int sensorLatencyMillis,
        boolean degradedExpected) {

    public static RoomViewResponse of(RoomProfile profile, long timeoutMillis) {
        return new RoomViewResponse(profile.roomId(), profile.name(), profile.thresholdCelsius(),
                profile.baselineCelsius(), profile.sensorLatencyMillis(), profile.slowDownstream(timeoutMillis));
    }
}
