package org.asura.rocketmq.domain;

import java.util.ArrayList;
import java.util.List;

/**
 * 一个运单的轨迹时间线，按 {@code sequence} 递增。
 *
 * <p>不可变：每次追加返回新实例，配合 {@code ConcurrentHashMap.compute} 可以不加锁地
 * 完成「判重 + 追加」这一个原子动作。</p>
 */
public record ParcelTimeline(String waybillNo, List<ParcelTrace> traces) {

    public ParcelTimeline {
        if (traces == null || traces.isEmpty()) {
            throw new IllegalArgumentException("时间线至少要有一条轨迹");
        }
        traces = List.copyOf(traces);
    }

    public static ParcelTimeline startingWith(ParcelTrace first) {
        return new ParcelTimeline(first.waybillNo(), List.of(first));
    }

    /** 当前已接收的最大序号，没有任何轨迹时是 0。 */
    public int lastSequence() {
        return traces.get(traces.size() - 1).sequence();
    }

    public TraceStatus latestStatus() {
        return traces.get(traces.size() - 1).status();
    }

    public ParcelTimeline append(ParcelTrace next) {
        List<ParcelTrace> extended = new ArrayList<>(traces);
        extended.add(next);
        return new ParcelTimeline(waybillNo, extended);
    }

    public int size() {
        return traces.size();
    }
}
