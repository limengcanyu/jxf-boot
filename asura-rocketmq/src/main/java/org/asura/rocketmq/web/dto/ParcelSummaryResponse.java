package org.asura.rocketmq.web.dto;

import org.asura.rocketmq.domain.ParcelTimeline;

/** 运单列表里的一行，不带完整轨迹。 */
public record ParcelSummaryResponse(String waybillNo, int count, String latestStatus) {

    public static ParcelSummaryResponse of(ParcelTimeline timeline) {
        return new ParcelSummaryResponse(timeline.waybillNo(), timeline.size(), timeline.latestStatus().name());
    }
}
