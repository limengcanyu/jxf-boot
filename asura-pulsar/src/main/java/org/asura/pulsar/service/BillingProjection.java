package org.asura.pulsar.service;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.asura.pulsar.domain.BilledOrder;
import org.asura.pulsar.domain.OrderEvent;
import org.springframework.stereotype.Service;

/**
 * 记账视图（billing 订阅的消费者落点）。
 *
 * <p>订阅类型是 Shared：同一订阅下多个实例分摊消息，消息顺序没有保证，
 * 所以折叠必须容忍乱序——{@link BilledOrder} 自带已处理序号，重复和迟到都在里面挡掉。</p>
 *
 * <p>关键点是"判断重复"和"折叠状态"放在同一个 {@code compute} 里完成：
 * 要么一起生效，要么因为业务异常一起不生效。分成两步（先记幂等表、再改状态）就会出现
 * "记了幂等但业务失败"的中间态，那条消息的重投会被当成重复丢掉。</p>
 *
 * <p>生产实现里这个 {@code compute} 应该换成数据库事务：{@code (order_id, sequence)} 唯一索引
 * + 状态行 {@code update ... where last_sequence < ?}，道理一样。</p>
 */
@Service
public class BillingProjection {

    private final Map<String, BilledOrder> orders = new ConcurrentHashMap<>();
    private final AtomicInteger accepted = new AtomicInteger();
    private final AtomicInteger dropped = new AtomicInteger();

    /**
     * 应用一个事件。重复或迟到的事件直接返回，不产生任何副作用。
     *
     * @throws org.asura.pulsar.support.exception.OrderEventRejectedException 业务校验失败，
     *         异常会一路抛到监听容器，由错误处理决定重试还是进死信
     */
    public void apply(OrderEvent event) {
        AtomicBoolean duplicate = new AtomicBoolean(false);
        orders.compute(event.orderId(), (orderId, current) -> {
            BilledOrder base = current == null ? BilledOrder.initial(orderId) : current;
            BilledOrder next = base.apply(event);
            if (next == base) {
                duplicate.set(true);
                return base;
            }
            return next;
        });
        if (duplicate.get()) {
            dropped.incrementAndGet();
        } else {
            accepted.incrementAndGet();
        }
    }

    /**
     * 单个订单视图，没见过返回 {@code null}。
     */
    public BilledOrder find(String orderId) {
        return orders.get(orderId);
    }

    /**
     * 全部订单，按订单号排序，方便断言与展示。
     */
    public List<BilledOrder> all() {
        return orders.values().stream()
                .sorted(Comparator.comparing(BilledOrder::orderId))
                .toList();
    }

    public int acceptedCount() {
        return accepted.get();
    }

    public int droppedCount() {
        return dropped.get();
    }

    public void clear() {
        orders.clear();
        accepted.set(0);
        dropped.set(0);
    }
}