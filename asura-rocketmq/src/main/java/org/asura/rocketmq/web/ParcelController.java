package org.asura.rocketmq.web;

import jakarta.validation.Valid;
import java.util.List;
import org.asura.rocketmq.domain.AlertKind;
import org.asura.rocketmq.domain.ParcelTimeline;
import org.asura.rocketmq.domain.ParcelTrace;
import org.asura.rocketmq.domain.PublishReceipt;
import org.asura.rocketmq.service.AlertInbox;
import org.asura.rocketmq.service.ParcelTracePublisher;
import org.asura.rocketmq.service.TraceProjection;
import org.asura.rocketmq.MessageTags;
import org.asura.rocketmq.exception.ParcelNotFoundException;
import org.asura.rocketmq.exception.TraceRejectedException;
import org.asura.rocketmq.web.dto.AlertViewResponse;
import org.asura.rocketmq.web.dto.ParcelStatsResponse;
import org.asura.rocketmq.web.dto.ParcelSummaryResponse;
import org.asura.rocketmq.web.dto.ParcelTimelineResponse;
import org.asura.rocketmq.web.dto.PublishResultResponse;
import org.asura.rocketmq.web.dto.TraceRecordRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 运单轨迹接口。
 *
 * <p>写接口一律返回 <b>202 Accepted</b>：消息进 broker 就算成功，轨迹要等消费者处理完才出现在
 * 时间线里。返回 200 会让调用方误以为「已经写入业务库」，随后的查询却查不到。</p>
 */
@RestController
@RequestMapping("/api")
public class ParcelController {

    private final ParcelTracePublisher publisher;
    private final TraceProjection projection;
    private final AlertInbox inbox;

    public ParcelController(ParcelTracePublisher publisher, TraceProjection projection, AlertInbox inbox) {
        this.publisher = publisher;
        this.projection = projection;
        this.inbox = inbox;
    }

    /** 上报正常轨迹，按运单号顺序入队。 */
    @PostMapping("/parcels/{waybillNo}/traces")
    public ResponseEntity<PublishResultResponse> appendTrace(@PathVariable String waybillNo,
                                                             @Valid @RequestBody TraceRecordRequest request) {
        ParcelTrace trace = request.toTrace(waybillNo);
        if (trace.isAlerting()) {
            throw new TraceRejectedException("EXCEPTION 状态请走 /alerts 接口，否则告警消费者收不到");
        }
        PublishReceipt receipt = publisher.publishTrace(trace);
        return ResponseEntity.accepted().body(PublishResultResponse.of(receipt, MessageTags.TRACE));
    }

    /** 上报异常告警，走 ALERT 标签。 */
    @PostMapping("/parcels/{waybillNo}/alerts")
    public ResponseEntity<PublishResultResponse> raiseAlert(@PathVariable String waybillNo,
                                                            @Valid @RequestBody TraceRecordRequest request) {
        ParcelTrace trace = request.toTrace(waybillNo);
        if (!trace.isAlerting()) {
            throw new TraceRejectedException("告警接口只接受 EXCEPTION 状态，实际 " + trace.status());
        }
        PublishReceipt receipt = publisher.publishAlert(trace);
        return ResponseEntity.accepted().body(PublishResultResponse.of(receipt, MessageTags.ALERT));
    }

    /** 投递一条延迟提醒：现在发，{@code reminder-delay-level} 对应的时间之后才被消费。 */
    @PostMapping("/parcels/{waybillNo}/reminders")
    public ResponseEntity<PublishResultResponse> scheduleReminder(@PathVariable String waybillNo,
                                                                  @Valid @RequestBody TraceRecordRequest request) {
        ParcelTrace trace = request.toTrace(waybillNo);
        // 提醒是"没动静了才要提醒"，已签收的运单再提醒没有意义，还会把告警收件箱搅浑
        if (trace.isTerminal()) {
            throw new TraceRejectedException("提醒不能携带终态轨迹，实际 " + trace.status());
        }
        boolean delivered = projection.find(waybillNo)
                .map(timeline -> timeline.latestStatus().isTerminal())
                .orElse(false);
        if (delivered) {
            throw new TraceRejectedException("运单已签收，不需要滞留提醒：" + waybillNo);
        }
        PublishReceipt receipt = publisher.publishReminder(trace);
        return ResponseEntity.accepted().body(PublishResultResponse.of(receipt, MessageTags.REMINDER));
    }

    /** 所有已有轨迹的运单。 */
    @GetMapping("/parcels")
    public List<ParcelSummaryResponse> listParcels() {
        return projection.all().stream().map(ParcelSummaryResponse::of).toList();
    }

    /** 单个运单的完整时间线。 */
    @GetMapping("/parcels/{waybillNo}")
    public ParcelTimelineResponse getParcel(@PathVariable String waybillNo) {
        ParcelTimeline timeline = projection.find(waybillNo).orElseThrow(() -> new ParcelNotFoundException(waybillNo));
        return ParcelTimelineResponse.of(timeline);
    }

    /** 告警收件箱，异常告警与超时提醒都在这里。 */
    @GetMapping("/alerts")
    public List<AlertViewResponse> listAlerts() {
        return inbox.all().stream().map(AlertViewResponse::of).toList();
    }

    /** 运行时计数。 */
    @GetMapping("/stats")
    public ParcelStatsResponse stats() {
        return new ParcelStatsResponse(
                projection.acceptedCount(),
                projection.skippedDuplicateCount(),
                projection.skippedOutOfOrderCount(),
                projection.rejectedAfterTerminalCount(),
                inbox.count(AlertKind.ALERT),
                inbox.count(AlertKind.REMINDER),
                publisher.publishedCount());
    }
}
