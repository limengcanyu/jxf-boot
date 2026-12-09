package org.asura.rocketmq.web.dto;

import java.util.List;
import org.asura.rocketmq.domain.ParcelTimeline;

/** 一个运单的完整时间线。 */
public record ParcelTimelineResponse(String waybillNo, int count, String latestStatus, List<TraceViewResponse> traces) {

    public static ParcelTimelineResponse of(ParcelTimeline timeline) {
        return new ParcelTimelineResponse(timeline.waybillNo(), timeline.size(),
                timeline.latestStatus().name(),
                timeline.traces().stream().map(TraceViewResponse::of).toList());
    }
}
