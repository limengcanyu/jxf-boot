package org.asura.webflux.web.dto;

import org.asura.webflux.domain.Diagnosis;

public record DiagnosisResponse(String roomId, String threadName, long blockingMillis, boolean onEventLoop) {

    public static DiagnosisResponse of(Diagnosis diagnosis) {
        return new DiagnosisResponse(diagnosis.roomId(), diagnosis.threadName(), diagnosis.blockingMillis(),
                diagnosis.onEventLoop());
    }
}
