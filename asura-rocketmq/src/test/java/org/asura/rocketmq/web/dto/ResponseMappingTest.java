package org.asura.rocketmq.web.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.asura.rocketmq.domain.AlertKind;
import org.asura.rocketmq.domain.ParcelTimeline;
import org.asura.rocketmq.domain.ParcelTrace;
import org.asura.rocketmq.domain.PublishReceipt;
import org.asura.rocketmq.domain.ReceivedAlert;
import org.asura.rocketmq.domain.TraceStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 这些 DTO 的字段名就是返回给调用方的 JSON key，改名等于改接口。
 * 映射本身很薄，但薄层出错（比如把 latestStatus 写成第一条的状态）不会被编译发现。
 */
@DisplayName("响应 DTO 映射")
class ResponseMappingTest {

    private static ParcelTimeline timeline() {
        return ParcelTimeline
                .startingWith(trace(1, TraceStatus.PICKED_UP))
                .append(trace(2, TraceStatus.DELIVERED));
    }

    @Test
    @DisplayName("PublishResultResponse：回执四个字段 + 实际 tag")
    void publishResult() {
        PublishResultResponse response =
                PublishResultResponse.of(new PublishReceipt("MSG-1", 3, 42L), "TRACE");

        assertThat(response.msgId()).isEqualTo("MSG-1");
        assertThat(response.queueId()).isEqualTo(3);
        assertThat(response.queueOffset()).isEqualTo(42L);
        assertThat(response.tag()).isEqualTo("TRACE");
    }

    @Test
    @DisplayName("ParcelSummaryResponse：条数取全量，状态取最后一条")
    void parcelSummary() {
        ParcelSummaryResponse summary = ParcelSummaryResponse.of(timeline());

        assertThat(summary.waybillNo()).isEqualTo("WB-1");
        assertThat(summary.count()).isEqualTo(2);
        assertThat(summary.latestStatus()).isEqualTo("DELIVERED");
    }

    @Test
    @DisplayName("ParcelTimelineResponse：完整轨迹按序，状态取最后一条")
    void parcelTimeline() {
        ParcelTimelineResponse response = ParcelTimelineResponse.of(timeline());

        assertThat(response.count()).isEqualTo(2);
        assertThat(response.latestStatus()).isEqualTo("DELIVERED");
        assertThat(response.traces()).extracting(TraceViewResponse::sequence).containsExactly(1, 2);
        assertThat(response.traces()).extracting(TraceViewResponse::status)
                .containsExactly("PICKED_UP", "DELIVERED");
    }

    @Test
    @DisplayName("TraceViewResponse：状态输出枚举名而不是中文描述")
    void traceView() {
        TraceViewResponse view = TraceViewResponse.of(trace(7, TraceStatus.IN_TRANSIT));

        assertThat(view.sequence()).isEqualTo(7);
        assertThat(view.status()).isEqualTo("IN_TRANSIT");
        assertThat(view.location()).isEqualTo("南阳中转场");
        assertThat(view.occurredAtEpochMilli()).isEqualTo(1_700_000_000_000L);
    }

    @Test
    @DisplayName("AlertViewResponse：kind 用枚举名，延迟量从两条时间戳算出来")
    void alertView() {
        ReceivedAlert alert = new ReceivedAlert(
                AlertKind.REMINDER, "WB-1", "IN_TRANSIT @南阳 (#2)", "MSG-1", 1_000L, 11_000L);

        AlertViewResponse view = AlertViewResponse.of(alert);

        assertThat(view.kind()).isEqualTo("REMINDER");
        assertThat(view.waybillNo()).isEqualTo("WB-1");
        assertThat(view.message()).contains("#2");
        assertThat(view.msgId()).isEqualTo("MSG-1");
        assertThat(view.deliveryDelayMillis()).isEqualTo(10_000L);
    }

    @Test
    @DisplayName("TraceRecordRequest：地点去空白，时间缺省取当前时间")
    void traceRecordRequest() {
        long before = System.currentTimeMillis();

        ParcelTrace trace = new TraceRecordRequest(3, TraceStatus.PICKED_UP, "  南阳中转场  ", null).toTrace("WB-9");

        assertThat(trace.waybillNo()).isEqualTo("WB-9");
        assertThat(trace.sequence()).isEqualTo(3);
        assertThat(trace.location()).as("前后空白要去掉，否则同一地点会出现两种写法").isEqualTo("南阳中转场");
        assertThat(trace.occurredAtEpochMilli()).isGreaterThanOrEqualTo(before);
    }

    @Test
    @DisplayName("TraceRecordRequest：传了时间就原样用，不被覆盖")
    void traceRecordRequestKeepsGivenTime() {
        ParcelTrace trace = new TraceRecordRequest(1, TraceStatus.PICKED_UP, "南阳", 1_700_000_000_123L)
                .toTrace("WB-9");

        assertThat(trace.occurredAtEpochMilli()).isEqualTo(1_700_000_000_123L);
    }

    @Test
    @DisplayName("ParcelStatsResponse：七个字段按位置构造，顺序错了不会编译报错，靠这里锁住")
    void parcelStats() {
        ParcelStatsResponse stats = new ParcelStatsResponse(1, 2, 3, 4, 5, 6, 7);

        assertThat(List.of(stats.acceptedTraces(), stats.skippedDuplicates(), stats.skippedOutOfOrder(),
                stats.rejectedAfterTerminal(), stats.alerts(), stats.reminders(), stats.publishedMessages()))
                .containsExactly(1, 2, 3, 4, 5, 6, 7);
    }

    @Test
    @DisplayName("PublishReceipt 与 ReceivedAlert 之间的延迟口径：消费时间 - broker 收到时间")
    void receivedAlertDelay() {
        ReceivedAlert alert = new ReceivedAlert(AlertKind.ALERT, "WB-1", "x", "MSG-1", 500L, 2_500L);

        assertThat(alert.deliveryDelayMillis()).isEqualTo(2_000L);
    }

    private static ParcelTrace trace(int sequence, TraceStatus status) {
        return new ParcelTrace("WB-1", sequence, status, "南阳中转场", 1_700_000_000_000L);
    }
}