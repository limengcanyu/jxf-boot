package org.asura.rocketmq.web.dto;

import org.asura.rocketmq.domain.ParcelTrace;

/** 单条轨迹的展示形态。 */
public record TraceViewResponse(int sequence, String status, String location, long occurredAtEpochMilli) {

    public static TraceViewResponse of(ParcelTrace trace) {
        return new TraceViewResponse(trace.sequence(), trace.status().name(), trace.location(), trace.occurredAtEpochMilli());
    }
}
