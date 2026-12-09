package org.asura.rocketmq.web.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.asura.rocketmq.domain.ParcelTrace;
import org.asura.rocketmq.domain.TraceStatus;

/**
 * 上报一条轨迹的请求体。
 *
 * @param sequence             运单内递增序号，从 1 开始
 * @param status               轨迹状态
 * @param location             发生地点
 * @param occurredAtEpochMilli 实际发生时间，省略则取当前时间
 */
public record TraceRecordRequest(
        @NotNull @Positive Integer sequence,
        @NotNull TraceStatus status,
        @NotNull @Size(min = 1, max = 128) String location,
        @Positive Long occurredAtEpochMilli) {

    public ParcelTrace toTrace(String waybillNo) {
        return new ParcelTrace(waybillNo, sequence, status, location.trim(),
                occurredAtEpochMilli == null ? System.currentTimeMillis() : occurredAtEpochMilli);
    }
}
