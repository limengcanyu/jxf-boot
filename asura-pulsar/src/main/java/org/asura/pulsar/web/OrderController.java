package org.asura.pulsar.web;

import jakarta.validation.Valid;
import java.util.List;
import org.apache.pulsar.client.api.MessageId;
import org.asura.pulsar.config.PulsarTopics;
import org.asura.pulsar.domain.BilledOrder;
import org.asura.pulsar.domain.OrderEvent;
import org.asura.pulsar.service.AuditTrail;
import org.asura.pulsar.service.BillingProjection;
import org.asura.pulsar.service.OrderEventPublisher;
import org.asura.pulsar.support.exception.OrderNotFoundException;
import org.asura.pulsar.web.dto.OrderViewResponse;
import org.asura.pulsar.web.dto.PlaceOrderRequest;
import org.asura.pulsar.web.dto.PublishResultResponse;
import org.asura.pulsar.web.dto.StatsResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 对外入口：发事件 + 查两个订阅各自算出来的结果。
 *
 * <p>发消息用 202：事件已经写进 broker，但两个订阅还没消费完，此刻查视图可能还是旧值。
 * 用 200 会误导调用方以为业务已经完成。</p>
 */
@RestController
@RequestMapping("/api")
public class OrderController {

    private final OrderEventPublisher publisher;
    private final BillingProjection billing;
    private final AuditTrail audit;
    private final PulsarTopics topics;

    public OrderController(OrderEventPublisher publisher, BillingProjection billing, AuditTrail audit, PulsarTopics topics) {
        this.publisher = publisher;
        this.billing = billing;
        this.audit = audit;
        this.topics = topics;
    }

    @PostMapping("/orders")
    public ResponseEntity<PublishResultResponse> place(@RequestBody @Valid PlaceOrderRequest request) {
        OrderEvent event = OrderEvent.of(request.orderId(), request.sequence(), request.type(), request.amount());
        MessageId messageId = publisher.publish(event);
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(new PublishResultResponse(topics.orderTopic(), event.orderId(), messageId.toString()));
    }

    @GetMapping("/orders")
    public List<BilledOrder> orders() {
        return billing.all();
    }

    @GetMapping("/orders/{orderId}")
    public OrderViewResponse order(@PathVariable String orderId) {
        BilledOrder billed = billing.find(orderId);
        if (billed == null) {
            throw new OrderNotFoundException(orderId);
        }
        return OrderViewResponse.of(billed, audit.of(orderId));
    }

    @GetMapping("/audit")
    public List<OrderViewResponse> audit() {
        return audit.snapshot().stream()
                .map(OrderEvent::orderId)
                .distinct()
                .map(orderId -> OrderViewResponse.of(requireBilled(orderId), audit.of(orderId)))
                .toList();
    }

    @GetMapping("/stats")
    public StatsResponse stats() {
        return new StatsResponse(
                publisher.publishedCount(),
                billing.acceptedCount(),
                billing.droppedCount(),
                audit.acceptedCount(),
                audit.droppedCount());
    }

    /**
     * 清空两个视图（不动 broker 里的消息，位点也不会回退）。冒烟和手测反复跑时用。
     */
    @DeleteMapping("/views")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reset() {
        billing.clear();
        audit.clear();
    }

    private BilledOrder requireBilled(String orderId) {
        BilledOrder billed = billing.find(orderId);
        return billed == null ? BilledOrder.initial(orderId) : billed;
    }
}