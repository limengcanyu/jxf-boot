package org.asura.sse.service;

import org.asura.sse.domain.OrderStatus;
import org.asura.sse.domain.OrderStatusEvent;
import org.asura.sse.exception.OrderNotFoundException;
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
 * <p>
 * 每条订单存的是 {@link OrderState}（状态 + 备注 + 变更时刻），不是一个裸枚举：如果只存状态，
 * 查询接口就没有"上次什么时候变的"和"为什么变"可给，只能拿 {@code Instant.now()} 顶上——
 * 那样客户端每次刷新看到的 {@code updatedAt} 都等于请求时间，备注更是永远查不到。
 */
@Service
public class OrderEventService {

    /** 广播频道：订阅这个频道的连接会收到所有订单状态变更 */
    public static final String CHANNEL = "orders";

    /** 事件名：前端用 addEventListener('order-status', ...) 接 */
    public static final String EVENT_TYPE = "order-status";

    private final Map<String, OrderState> orders = new ConcurrentHashMap<>();
    private final SseBroadcaster broadcaster;

    public OrderEventService(SseBroadcaster broadcaster) {
        this.broadcaster = broadcaster;
        reset();
    }

    public void reset() {
        Instant now = Instant.now();
        orders.clear();
        orders.put("ORD-1", new OrderState(OrderStatus.CREATED, null, now));
        orders.put("ORD-2", new OrderState(OrderStatus.PAID, null, now));
    }

    public List<OrderStatusEvent> findAll() {
        return orders.entrySet().stream()
                .map(entry -> toEvent(entry.getKey(), entry.getValue()))
                .sorted(Comparator.comparing(OrderStatusEvent::orderNo))
                .toList();
    }

    public OrderStatusEvent find(String orderNo) {
        OrderState state = orders.get(orderNo);
        if (state == null) {
            throw new OrderNotFoundException(orderNo);
        }
        return toEvent(orderNo, state);
    }

    /**
     * 改状态并推送。返回发布出去的事件 id，客户端可用它做幂等或断线后回查。
     * <p>
     * 用 {@code computeIfPresent} 而不是"先 {@code containsKey} 再 {@code put}"：后者在检查与写入之间
     * 有窗口，期间订单若被移除，就会推出一条"订单不存在"的事件。
     */
    public PublishResult updateStatus(String orderNo, OrderStatus status, String remark) {
        Instant updatedAt = Instant.now();
        OrderState updated = orders.computeIfPresent(orderNo,
                (key, current) -> new OrderState(status, remark, updatedAt));
        if (updated == null) {
            throw new OrderNotFoundException(orderNo);
        }
        OrderStatusEvent event = toEvent(orderNo, updated);
        var outcome = broadcaster.publish(CHANNEL, EVENT_TYPE, event);
        return new PublishResult(event, outcome.event().id(), outcome.delivered());
    }

    private static OrderStatusEvent toEvent(String orderNo, OrderState state) {
        return new OrderStatusEvent(orderNo, state.status().name(), state.remark(), state.updatedAt());
    }

    /**
     * 订单当前状态。{@code updatedAt} 是这次变更真正发生的时刻，不是查询时刻。
     */
    record OrderState(OrderStatus status, String remark, Instant updatedAt) {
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