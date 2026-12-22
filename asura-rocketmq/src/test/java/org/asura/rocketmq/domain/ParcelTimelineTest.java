package org.asura.rocketmq.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 时间线是不可变值：判重靠 {@code lastSequence}，追加靠返回新实例，
 * 这两点决定了 {@code ConcurrentHashMap.compute} 里可以不加锁。
 */
class ParcelTimelineTest {

    private static ParcelTrace trace(int sequence, TraceStatus status) {
        return new ParcelTrace("WB-1", sequence, status, "南阳", 1_700_000_000_000L + sequence);
    }

    @Test
    @DisplayName("首条轨迹决定初始状态")
    void shouldStartWithFirstTrace() {
        ParcelTimeline timeline = ParcelTimeline.startingWith(trace(1, TraceStatus.PICKED_UP));

        assertThat(timeline.waybillNo()).isEqualTo("WB-1");
        assertThat(timeline.size()).isEqualTo(1);
        assertThat(timeline.lastSequence()).isEqualTo(1);
        assertThat(timeline.latestStatus()).isEqualTo(TraceStatus.PICKED_UP);
    }

    @Test
    @DisplayName("追加后序号与状态都前进")
    void shouldAdvanceOnAppend() {
        ParcelTimeline timeline = ParcelTimeline.startingWith(trace(1, TraceStatus.PICKED_UP))
                .append(trace(2, TraceStatus.IN_TRANSIT))
                .append(trace(3, TraceStatus.DELIVERED));

        assertThat(timeline.size()).isEqualTo(3);
        assertThat(timeline.lastSequence()).isEqualTo(3);
        assertThat(timeline.latestStatus()).isEqualTo(TraceStatus.DELIVERED);
    }

    @Test
    @DisplayName("追加不修改原实例")
    void shouldNotMutateOriginal() {
        ParcelTimeline original = ParcelTimeline.startingWith(trace(1, TraceStatus.PICKED_UP));
        ParcelTimeline extended = original.append(trace(2, TraceStatus.IN_TRANSIT));

        assertThat(original.size()).isEqualTo(1);
        assertThat(extended.size()).isEqualTo(2);
    }

    @Test
    @DisplayName("构造后外部再改传入列表也不影响时间线")
    void shouldDefensivelyCopy() {
        List<ParcelTrace> mutable = new ArrayList<>(List.of(trace(1, TraceStatus.PICKED_UP)));
        ParcelTimeline timeline = new ParcelTimeline("WB-1", mutable);

        mutable.add(trace(2, TraceStatus.IN_TRANSIT));

        assertThat(timeline.size()).isEqualTo(1);
        assertThatThrownBy(() -> timeline.traces().add(trace(3, TraceStatus.DELIVERED)))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("空时间线不允许构造")
    void shouldRejectEmptyTimeline() {
        assertThatThrownBy(() -> new ParcelTimeline("WB-1", List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("至少要有一条轨迹");
    }

    @Test
    @DisplayName("traces 为 null 也不允许构造（不是只有空列表才拦）")
    void shouldRejectNullTraces() {
        assertThatThrownBy(() -> new ParcelTimeline("WB-1", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("至少要有一条轨迹");
    }
}
