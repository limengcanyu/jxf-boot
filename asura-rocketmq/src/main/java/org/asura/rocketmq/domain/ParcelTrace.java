package org.asura.rocketmq.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.util.Objects;

/**
 * 一条运单轨迹。
 *
 * <p>{@code sequence} 由发货方按运单单调递增，是顺序消费与幂等判重的唯一依据：
 * 消息可能因重投而重复，但同一运单的轨迹序号不会重复。</p>
 *
 * @param waybillNo            运单号，同时用作消息 key
 * @param sequence             运单内递增序号，从 1 开始
 * @param status               轨迹状态
 * @param location             发生地点
 * @param occurredAtEpochMilli 实际发生时间（毫秒戳），不是发送时间
 */
public record ParcelTrace(
        String waybillNo,
        int sequence,
        TraceStatus status,
        String location,
        long occurredAtEpochMilli) {

    public ParcelTrace {
        if (waybillNo == null || waybillNo.isBlank()) {
            throw new IllegalArgumentException("运单号不能为空");
        }
        if (waybillNo.length() > 64) {
            throw new IllegalArgumentException("运单号长度不能超过 64，实际 " + waybillNo.length());
        }
        if (sequence <= 0) {
            throw new IllegalArgumentException("轨迹序号从 1 开始，实际 " + sequence);
        }
        Objects.requireNonNull(status, "轨迹状态不能为空");
        if (location == null || location.isBlank()) {
            throw new IllegalArgumentException("轨迹地点不能为空");
        }
        if (occurredAtEpochMilli <= 0) {
            throw new IllegalArgumentException("发生时间必须是正数毫秒戳，实际 " + occurredAtEpochMilli);
        }
    }

    /**
     * 是否为终态：签收后不应再有新轨迹。
     *
     * <p>{@code @JsonIgnore} 不能省：Jackson 把 {@code isXxx()} 当 bean 属性写出（这里会多出
     * {@code terminal} 与 {@code alerting} 两个字段），而 record 反序列化只认 5 个组件，
     * 开关 {@code fail-on-unknown-properties: true} 之后「自己发出去的消息自己解不回来」，
     * 消费端持续重投直到超时。</p>
     */
    @JsonIgnore
    public boolean isTerminal() {
        return status.isTerminal();
    }

    /** 是否属于需要告警的轨迹（异常件走 ALERT 标签单独投递）。 */
    @JsonIgnore
    public boolean isAlerting() {
        return status == TraceStatus.EXCEPTION;
    }
}
