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

    /**
     * 重复（序号与最后一条相同）与乱序（序号比最后一条小）是两件事，计数也要分开。
     *
     * <p>之前这条用例发的是 {@code sequence = 2}，而时间线已经到 3——那是"迟到的旧轨迹"，不是重复。
     * 它能通过是因为 {@code skippedDuplicates} 当时是个兜底计数，乱序也算进去；计数互斥之后，
     * 用例必须按真实语义各发一条，否则测的是"两个数一起涨"。
     */
    @Test
    @DisplayName("重复与乱序分别计数，时间线长度都不变")
    void shouldCountDuplicateAndOutOfOrderSeparately() {
        String waybill = newWaybill();
        publisher.publishTrace(trace(waybill, 1, TraceStatus.PICKED_UP));
        publisher.publishTrace(trace(waybill, 2, TraceStatus.IN_TRANSIT));
        publisher.publishTrace(trace(waybill, 3, TraceStatus.OUT_FOR_DELIVERY));

        Wait.until(() -> projection.find(waybill).map(timeline -> timeline.size() == 3).orElse(false),
                WAIT, "前三条轨迹应被消费");

        int duplicatesBefore = projection.skippedDuplicateCount();
        int outOfOrderBefore = projection.skippedOutOfOrderCount();

        // 重投最后一条：序号相同 → 重复
        publisher.publishTrace(trace(waybill, 3, TraceStatus.OUT_FOR_DELIVERY));
        Wait.until(() -> projection.skippedDuplicateCount() > duplicatesBefore,
                WAIT, "重复序号应记为重复");

        // 迟到的旧轨迹：序号小于最后一条 → 乱序，且不能同时算成重复
        publisher.publishTrace(trace(waybill, 2, TraceStatus.IN_TRANSIT));
        Wait.until(() -> projection.skippedOutOfOrderCount() > outOfOrderBefore,
                WAIT, "迟到的旧轨迹应记为乱序");

        assertThat(projection.find(waybill).orElseThrow().size()).isEqualTo(3);
        assertThat(projection.skippedDuplicateCount()).isEqualTo(duplicatesBefore + 1);
        assertThat(projection.skippedOutOfOrderCount()).isEqualTo(outOfOrderBefore + 1);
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
