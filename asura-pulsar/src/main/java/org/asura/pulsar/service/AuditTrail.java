package org.asura.pulsar.service;

import java.util.ArrayList;
import java.util.List;
import org.asura.pulsar.domain.OrderEvent;
import org.asura.pulsar.support.IdempotencyStore;
import org.springframework.stereotype.Service;

/**
 * 审计流（audit 订阅的消费者落点）。
 *
 * <p>同一 topic、另一个订阅，从自己独立的游标开始消费，与记账订阅互不影响。
 * 订阅类型是 Exclusive：审计要求"顺序完整"，不接受分摊消费带来的乱序。</p>
 *
 * <p>去重仍然要做——Exclusive 只保证一条消息同时只给一个消费者，不保证只给一次。</p>
 */
@Service
public class AuditTrail {

    private final IdempotencyStore idempotency = new IdempotencyStore();
    private final List<OrderEvent> events = new ArrayList<>();

    public void append(OrderEvent event) {
        if (!idempotency.accept(event.orderId(), event.sequence())) {
            return;
        }
        synchronized (events) {
            events.add(event);
        }
    }

    /**
     * 审计流快照，按到达顺序（即事件顺序）。
     */
    public List<OrderEvent> snapshot() {
        synchronized (events) {
            return List.copyOf(events);
        }
    }

    /**
     * 某个订单的审计轨迹。
     */
    public List<OrderEvent> of(String orderId) {
        return snapshot().stream().filter(event -> event.orderId().equals(orderId)).toList();
    }

    public int acceptedCount() {
        return idempotency.acceptedCount();
    }

    public int droppedCount() {
        return idempotency.droppedCount();
    }

    public void clear() {
        synchronized (events) {
            events.clear();
        }
        idempotency.clear();
    }
}