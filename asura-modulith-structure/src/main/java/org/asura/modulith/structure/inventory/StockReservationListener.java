package org.asura.modulith.structure.inventory;

import org.asura.modulith.structure.shared.event.OrderPlacedEvent;
import org.asura.modulith.structure.shared.event.StockReservedEvent;
import org.asura.modulith.structure.shared.event.StockShortageEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * 收到下单事件后扣库存，并回发结果。
 * <p>
 * 成功和失败都发结果事件：库存不够、商品不存在、数量非法都是<b>业务结果</b>，订单要据此收口成
 * CONFIRMED 或 REJECTED。只有真正的技术故障（连不上库之类）才让异常冒泡——那时 Modulith 会把事件
 * 标成 {@code FAILED} 留在 {@code event_publication} 表里等重投，<b>但它不会自动重投</b>，
 * 需要人工触发 republish（或开 {@code republish-outstanding-events-on-restart}，或自己写补偿任务）。
 * <p>
 * 反过来，如果把"商品不存在"也当成故障抛出去，订单会永远停在 PENDING，事件表里躺满永远不会成功的
 * {@code FAILED} 行——补录商品也不会让它自愈。
 */
@Component
public class StockReservationListener {

    private static final Logger log = LoggerFactory.getLogger(StockReservationListener.class);

    private final InventoryService inventoryService;
    private final ApplicationEventPublisher events;

    public StockReservationListener(InventoryService inventoryService, ApplicationEventPublisher events) {
        this.inventoryService = inventoryService;
        this.events = events;
    }

    @ApplicationModuleListener
    public void onOrderPlaced(OrderPlacedEvent event) {
        StockReservation result = inventoryService.tryReserve(event.productId(), event.quantity());

        if (result.reserved()) {
            log.info("订单 {} 库存已锁定：商品 {} × {}", event.orderId(), event.productId(), event.quantity());
            events.publishEvent(new StockReservedEvent(event.orderId()));
        } else {
            log.info("订单 {} 库存未锁定（{}）：需要 {}，可用 {}",
                    event.orderId(), result.cause(), event.quantity(), result.available());
            events.publishEvent(new StockShortageEvent(event.orderId(), event.productId(),
                    event.quantity(), result.available(), result.cause()));
        }
    }
}