package org.asura.modulith.structure.order;

import org.asura.modulith.structure.shared.event.StockReservedEvent;
import org.asura.modulith.structure.shared.event.StockShortageEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * 结算：把库存模块的结果事件写回订单状态。
 * <p>
 * {@code @ApplicationModuleListener} = 事务提交后异步执行 + 独立事务 + 受事件发布注册表保护：
 * 监听器抛异常时事件会留在表里（状态 FAILED），可以重投，不会因为进程重启而消失。
 * <p>
 * 方法上<b>不要</b>再标 {@code @Transactional}：该注解本身已带 {@code propagation = REQUIRES_NEW}，
 * 再叠一个默认的 REQUIRED 会让 Spring Framework 7 在启动阶段直接报
 * "must not be annotated with @Transactional unless ... REQUIRES_NEW or NOT_SUPPORTED"。
 */
@Component
public class OrderSettlementListener {

    private static final Logger log = LoggerFactory.getLogger(OrderSettlementListener.class);

    private final OrderRepository repository;

    public OrderSettlementListener(OrderRepository repository) {
        this.repository = repository;
    }

    @ApplicationModuleListener
    public void onStockReserved(StockReservedEvent event) {
        int updated = repository.settle(event.orderId(), OrderStatus.CONFIRMED, null);
        if (updated == 0) {
            log.warn("订单 {} 不在 PENDING 状态，忽略库存确认事件", event.orderId());
            return;
        }
        log.info("订单 {} 已确认", event.orderId());
    }

    @ApplicationModuleListener
    public void onStockShortage(StockShortageEvent event) {
        // 原因由库存模块给，订单侧只负责套上"商品/需要/可用"这几个可核对的数字。
        // 老版本事件没有 cause，回落成"库存不足"，避免历史事件重投时写出 "null：商品 …"。
        String cause = event.cause() == null || event.cause().isBlank() ? "库存不足" : event.cause();
        String reason = "%s：商品 %d 需要 %d，可用 %d"
                .formatted(cause, event.productId(), event.requested(), event.available());
        int updated = repository.settle(event.orderId(), OrderStatus.REJECTED, reason);
        if (updated == 0) {
            log.warn("订单 {} 不在 PENDING 状态，忽略库存不足事件", event.orderId());
            return;
        }
        log.info("订单 {} 已拒绝：{}", event.orderId(), reason);
    }
}
