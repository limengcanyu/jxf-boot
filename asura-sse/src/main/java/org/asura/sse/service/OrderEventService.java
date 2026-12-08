package org.asura.sse.service;

import org.asura.sse.domain.OrderStatus;
import org.asura.sse.domain.OrderStatusEvent;
import org.asura.sse.service.exception.OrderNotFoundException;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 订单状态。演示重点是"状态一变就推"，所以存储用内存表；真实项目把这两步换成
 * "更新数据库 + 发领域事件"，推送逻辑一行不用改。
 * <p>
 * 注意推送发生在状态更新之后、同一个请求里：这是最薄的实现，也是最容易漏掉事务边界的实现。
 * 生产上更稳的做法是提交后再推（{@code TransactionalEventListener(AFTER_COMMIT)}），
 * 否则事务回滚了消息已经发出去了。
 */
@Service
public class OrderEventService {

    /** 广播频道：订阅这个频道的连接会收到所有订单状态变更 */
    public static final String CHANNEL = "orders";

    /** 事件名：前端用 addEventListener('order-status', ...) 接 */
    public static final String EVENT_TYPE = "order-status";

    private final Map<String, OrderStatus> statuses = new ConcurrentHashMap<>();
    private final SseBroadcaster broadcaster;

    public OrderEventService(SseBroadcaster broadcaster) {
        this.broadcaster = broadcaster;
        reset();
    }

    public void reset() {
        statuses.clear();
        statuses.put("ORD-1", OrderStatus.CREATED);
        statuses.put("ORD-2", OrderStatus.PAID);
    }

    public List<OrderStatusEvent> findAll() {
        Instant now = Instant.now();
        return statuses.entrySet().stream()
                .map(entry -> new OrderStatusEvent(entry.getKey(), entry.getValue().name(), null, now))
                .sorted(Comparator.comparing(OrderStatusEvent::orderNo))
                .toList();
    }

    public OrderStatusEvent find(String orderNo) {
        OrderStatus status = statuses.get(orderNo);
        if (status == null) {
            throw new OrderNotFoundException(orderNo);
        }
        return new OrderStatusEvent(orderNo, status.name(), null, Instant.now());
    }

    /**
     * 改状态并推送。返回发布出去的事件 id，客户端可用它做幂等或断线后回查。
     */
    public PublishResult updateStatus(String orderNo, OrderStatus status, String remark) {
        if (!statuses.containsKey(orderNo)) {
            throw new OrderNotFoundException(orderNo);
        }
        statuses.put(orderNo, status);
        OrderStatusEvent event = new OrderStatusEvent(orderNo, status.name(), remark, Instant.now());
        var outcome = broadcaster.publish(CHANNEL, EVENT_TYPE, event);
        return new PublishResult(event, outcome.event().id(), outcome.delivered());
    }

    /**
     * 推送结果。
     *
     * @param eventId   事件序号，可用于回查或幂等
     * @param delivered 实际送达的连接数，0 表示当前没人订阅
     */
    public record PublishResult(OrderStatusEvent event, long eventId, int delivered) {
    }
}