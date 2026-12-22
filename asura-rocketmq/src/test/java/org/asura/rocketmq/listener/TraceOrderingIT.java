package org.asura.rocketmq.listener;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Set;
import org.asura.rocketmq.AbstractParcelIT;
import org.asura.rocketmq.domain.ParcelTimeline;
import org.asura.rocketmq.domain.ParcelTrace;
import org.asura.rocketmq.domain.PublishReceipt;
import org.asura.rocketmq.domain.TraceStatus;
import org.asura.test.Wait;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 顺序语义的端到端验证：同一运单的消息既落在同一个队列，也按序号被消费。
 */
class TraceOrderingIT extends AbstractParcelIT {

    /**
     * 一条运单只会签收一次：签收之后的轨迹会被投影层按终态拒绝，所以 DELIVERED 只放在最后一条，
     * 前面的序号复用派送中状态。
     */
    private static TraceStatus statusAt(int sequence) {
        return switch (sequence) {
            case 1 -> TraceStatus.PICKED_UP;
            case 2, 3 -> TraceStatus.IN_TRANSIT;
            case 8 -> TraceStatus.DELIVERED;
            default -> TraceStatus.OUT_FOR_DELIVERY;
        };
    }

    @Test
    @DisplayName("同一运单 8 条轨迹全部落到同一队列，并按序号进时间线")
    void shouldConsumeInOrderAndPinToSameQueue() {
        String waybill = newWaybill();
        Set<Integer> queueIds = new HashSet<>();

        for (int sequence = 1; sequence <= 8; sequence++) {
            PublishReceipt receipt = publisher.publishTrace(trace(waybill, sequence, statusAt(sequence)));
            queueIds.add(receipt.queueId());
        }

        Wait.until(() -> projection.find(waybill).map(timeline -> timeline.size() == 8).orElse(false),
                WAIT, "8 条轨迹应全部进入时间线");

        ParcelTimeline timeline = projection.find(waybill).orElseThrow();
        assertThat(timeline.traces())
                .extracting(ParcelTrace::sequence)
                .containsExactly(1, 2, 3, 4, 5, 6, 7, 8);
        assertThat(timeline.latestStatus()).isEqualTo(TraceStatus.DELIVERED);

        // 顺序消息的第一半：同一运单必须落在同一队列，否则队列内有序也救不了运单内乱序
        assertThat(queueIds).hasSize(1);
    }

    @Test
    @DisplayName("重复序号被消费端识别并忽略，时间线长度不变")
    void shouldIgnoreDuplicateSequence() {
        String waybill = newWaybill();
        publisher.publishTrace(trace(waybill, 1, TraceStatus.PICKED_UP));
        publisher.publishTrace(trace(waybill, 2, TraceStatus.IN_TRANSIT));
        publisher.publishTrace(trace(waybill, 3, TraceStatus.OUT_FOR_DELIVERY));

        Wait.until(() -> projection.find(waybill).map(timeline -> timeline.size() == 3).orElse(false),
                WAIT, "前三条轨迹应被消费");

        int skippedBefore = projection.skippedDuplicateCount();
        publisher.publishTrace(trace(waybill, 2, TraceStatus.IN_TRANSIT));

        Wait.until(() -> projection.skippedDuplicateCount() > skippedBefore,
                WAIT, "重复序号应被记为跳过");

        assertThat(projection.find(waybill).orElseThrow().size()).isEqualTo(3);
        assertThat(projection.skippedDuplicateCount()).isGreaterThan(skippedBefore);
    }

    @Test
    @DisplayName("ALERT 标签只进告警收件箱，不进轨迹时间线")
    void shouldRouteAlertOnlyToAlertConsumer() {
        String waybill = newWaybill();

        publisher.publishAlert(trace(waybill, 9, TraceStatus.EXCEPTION));

        Wait.until(() -> inbox.byKind(org.asura.rocketmq.domain.AlertKind.ALERT).stream()
                .anyMatch(alert -> alert.waybillNo().equals(waybill)), WAIT, "告警消费者应收到 ALERT");

        // 轨迹消费者只订阅 TRACE，这条消息对它不可见
        assertThat(projection.find(waybill)).isEmpty();
    }
}
