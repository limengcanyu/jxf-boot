package org.asura.rocketmq.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import org.asura.rocketmq.MessageTags;
import org.asura.rocketmq.domain.AlertKind;
import org.asura.rocketmq.domain.ParcelTimeline;
import org.asura.rocketmq.domain.ParcelTrace;
import org.asura.rocketmq.domain.PublishReceipt;
import org.asura.rocketmq.domain.ReceivedAlert;
import org.asura.rocketmq.domain.TraceStatus;
import org.asura.rocketmq.exception.ParcelNotFoundException;
import org.asura.rocketmq.exception.TraceRejectedException;
import org.asura.rocketmq.service.AlertInbox;
import org.asura.rocketmq.service.ParcelTracePublisher;
import org.asura.rocketmq.service.TraceProjection;
import org.asura.rocketmq.web.dto.ParcelStatsResponse;
import org.asura.rocketmq.web.dto.TraceRecordRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * 接口层的两个硬约定：<b>写接口一律 202</b>（进 broker ≠ 已落业务库），
 * <b>tag 与接口一一对应</b>（轨迹走 TRACE、异常走 ALERT、提醒走 REMINDER）。
 *
 * <p>还有一条容易漏的业务规则：EXCEPTION 状态必须走 {@code /alerts}，
 * 从 {@code /traces} 进来时告警消费者根本收不到，所以要在入口拒掉。
 */
class ParcelControllerTest {

    private final ParcelTracePublisher publisher = mock(ParcelTracePublisher.class);

    private final TraceProjection projection = mock(TraceProjection.class);

    private final AlertInbox inbox = mock(AlertInbox.class);

    private final ParcelController controller = new ParcelController(publisher, projection, inbox);

    @Test
    @DisplayName("上报轨迹：202 + tag=TRACE + 回执字段透出")
    void appendTraceReturns202() {
        when(publisher.publishTrace(any())).thenReturn(new PublishReceipt("MSG-1", 3, 99L));

        ResponseEntity<?> response = controller.appendTrace("WB-1", request(TraceStatus.IN_TRANSIT));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(response.getBody().toString())
                .contains("MSG-1").contains("queueId=3").contains("TRACE");
    }

    @Test
    @DisplayName("EXCEPTION 走 /traces 被拒，避免告警消费者收不到")
    void appendTraceRejectsExceptionStatus() {
        assertThatThrownBy(() -> controller.appendTrace("WB-1", request(TraceStatus.EXCEPTION)))
                .isInstanceOf(TraceRejectedException.class)
                .hasMessageContaining("/alerts");
        verify(publisher, never()).publishTrace(any());
    }

    @Test
    @DisplayName("上报告警：202 + tag=ALERT")
    void raiseAlertReturns202() {
        when(publisher.publishAlert(any())).thenReturn(new PublishReceipt("MSG-2", 1, 5L));

        ResponseEntity<?> response = controller.raiseAlert("WB-1", request(TraceStatus.EXCEPTION));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(response.getBody().toString()).contains("ALERT");
    }

    @Test
    @DisplayName("非 EXCEPTION 走 /alerts 也被拒，两个接口的边界是对称的")
    void raiseAlertRejectsNonExceptionStatus() {
        assertThatThrownBy(() -> controller.raiseAlert("WB-1", request(TraceStatus.IN_TRANSIT)))
                .isInstanceOf(TraceRejectedException.class)
                .hasMessageContaining("EXCEPTION");
        verify(publisher, never()).publishAlert(any());
    }

    @Test
    @DisplayName("提醒：202 + tag=REMINDER，任何状态都能投")
    void scheduleReminderReturns202() {
        when(publisher.publishReminder(any())).thenReturn(new PublishReceipt("MSG-3", 2, 1L));

        ResponseEntity<?> response = controller.scheduleReminder("WB-1", request(TraceStatus.IN_TRANSIT));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(response.getBody().toString()).contains("REMINDER");
        verify(publisher).publishReminder(any());
    }

    @Test
    @DisplayName("运单列表按投影排序给出摘要")
    void listParcels() {
        ParcelTimeline timeline = ParcelTimeline.startingWith(trace(1, TraceStatus.PICKED_UP)).append(trace(2, TraceStatus.DELIVERED));
        when(projection.all()).thenReturn(List.of(timeline));

        assertThat(controller.listParcels())
                .singleElement()
                .satisfies(summary -> {
                    assertThat(summary.waybillNo()).isEqualTo("WB-1");
                    assertThat(summary.count()).isEqualTo(2);
                    assertThat(summary.latestStatus()).isEqualTo("DELIVERED");
                });
    }

    @Test
    @DisplayName("查单个运单：命中给完整时间线")
    void getParcelFound() {
        when(projection.find("WB-1"))
                .thenReturn(Optional.of(ParcelTimeline.startingWith(trace(1, TraceStatus.PICKED_UP))));

        assertThat(controller.getParcel("WB-1").traces()).hasSize(1);
        assertThat(controller.getParcel("WB-1").latestStatus()).isEqualTo("PICKED_UP");
    }

    @Test
    @DisplayName("查不到运单 → ParcelNotFoundException（由 advice 转 404）")
    void getParcelMissing() {
        when(projection.find("WB-X")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> controller.getParcel("WB-X"))
                .isInstanceOf(ParcelNotFoundException.class)
                .hasMessageContaining("WB-X");
    }

    @Test
    @DisplayName("告警收件箱：kind 用枚举名，延迟量带出来")
    void listAlerts() {
        when(inbox.all()).thenReturn(List.of(
                new ReceivedAlert(AlertKind.ALERT, "WB-1", "EXCEPTION @南阳 (#1)", "MSG-1", 1_000L, 1_500L)));

        assertThat(controller.listAlerts())
                .singleElement()
                .satisfies(alert -> {
                    assertThat(alert.kind()).isEqualTo("ALERT");
                    assertThat(alert.deliveryDelayMillis()).isEqualTo(500L);
                });
    }

    @Test
    @DisplayName("计数接口：六个计数各取各的来源，别串线")
    void stats() {
        when(projection.acceptedCount()).thenReturn(7);
        when(projection.skippedDuplicateCount()).thenReturn(2);
        when(projection.skippedOutOfOrderCount()).thenReturn(1);
        when(inbox.count(AlertKind.ALERT)).thenReturn(3);
        when(inbox.count(AlertKind.REMINDER)).thenReturn(4);
        when(publisher.publishedCount()).thenReturn(9);

        ParcelStatsResponse stats = controller.stats();

        assertThat(stats.acceptedTraces()).isEqualTo(7);
        assertThat(stats.skippedDuplicates()).isEqualTo(2);
        assertThat(stats.skippedOutOfOrder()).isEqualTo(1);
        assertThat(stats.alerts()).isEqualTo(3);
        assertThat(stats.reminders()).isEqualTo(4);
        assertThat(stats.publishedMessages()).isEqualTo(9);
    }

    private static TraceRecordRequest request(TraceStatus status) {
        return new TraceRecordRequest(1, status, " 南阳中转场 ", null);
    }

    private static ParcelTrace trace(int sequence, TraceStatus status) {
        return new ParcelTrace("WB-1", sequence, status, "南阳中转场", 1_700_000_000_000L);
    }

    /** 引用一下常量，避免 IDE 提示未使用（同时说明 tag 常量确实被断言依赖） */
    @SuppressWarnings("unused")
    private static final String TRACE_TAG = MessageTags.TRACE;

    /**
     * 提醒的语义是"还没到就别提醒"。给一条已签收的轨迹排提醒，
     * 收件箱里就会出现"DELIVERED 滞留预警"这种自相矛盾的条目。
     */
    @Test
    @DisplayName("提醒不能携带终态轨迹 → 400，且不发给 broker")
    void reminderRejectsTerminalTrace() {
        assertThatThrownBy(() -> controller.scheduleReminder("WB-1", request(TraceStatus.DELIVERED)))
                .isInstanceOf(TraceRejectedException.class)
                .hasMessageContaining("终态");

        verify(publisher, never()).publishReminder(any());
    }

    @Test
    @DisplayName("运单已签收时不再排提醒 → 400（哪怕请求体写的是运输中）")
    void reminderRejectsDeliveredWaybill() {
        when(projection.find("WB-1")).thenReturn(Optional.of(
                ParcelTimeline.startingWith(trace(1, TraceStatus.DELIVERED))));

        assertThatThrownBy(() -> controller.scheduleReminder("WB-1", request(TraceStatus.IN_TRANSIT)))
                .isInstanceOf(TraceRejectedException.class)
                .hasMessageContaining("已签收");

        verify(publisher, never()).publishReminder(any());
    }

    @Test
    @DisplayName("未签收运单的提醒照常发出（回归保护：新校验不能把正常路径掐掉）")
    void reminderStillWorksForActiveWaybill() {
        when(projection.find("WB-1")).thenReturn(Optional.of(
                ParcelTimeline.startingWith(trace(1, TraceStatus.IN_TRANSIT))));
        when(publisher.publishReminder(any())).thenReturn(new PublishReceipt("MSG-3", 2, 1L));

        ResponseEntity<?> response = controller.scheduleReminder("WB-1", request(TraceStatus.IN_TRANSIT));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        verify(publisher).publishReminder(any());
    }
}
