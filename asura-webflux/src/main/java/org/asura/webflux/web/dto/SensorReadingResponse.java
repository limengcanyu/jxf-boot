package org.asura.webflux.web.dto;

import org.asura.webflux.domain.SensorReading;

public record SensorReadingResponse(String roomId, double celsius, boolean overheating, long atEpochMilli) {

    public static SensorReadingResponse of(SensorReading reading) {
        return new SensorReadingResponse(reading.roomId(), reading.celsius(), reading.overheating(),
                reading.atEpochMilli());
    }
}
