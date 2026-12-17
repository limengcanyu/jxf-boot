package org.asura.modulith.structure.inventory;

import org.asura.modulith.structure.shared.event.OrderPlacedEvent;
import org.asura.modulith.structure.shared.event.StockReservedEvent;
import org.asura.modulith.structure.shared.event.StockShortageEvent;
import org.asura.modulith.structure.shared.exception.ProductNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * 收到下单事件后扣库存，并回发结果。
 * <p>
 * 抛异常（例如商品不存在）时不会丢事件：Spring Modulith 会把它标成 {@code FAILED} 留在
 * {@code event_publication} 表里。<b>但它不会自动重投</b>——需要人工触发 republish（或者接一个
 * 定时扫描 FAILED 的补偿任务），补好商品数据之后再投一次才会成功。别把"事件在表里"当成"马上会自愈"。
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
        StockReservation result;
        try {
            result = inventoryService.tryReserve(event.productId(), event.quantity());
        } catch (ProductNotFoundException ex) {
            log.error("订单 {} 的商品不存在，事件留在注册表等待重投", event.orderId(), ex);
            throw ex;
        }

        if (result.reserved()) {
            log.info("订单 {} 库存已锁定：商品 {} × {}", event.orderId(), event.productId(), event.quantity());
            events.publishEvent(new StockReservedEvent(event.orderId()));
        } else {
            log.info("订单 {} 库存不足：需要 {}，可用 {}", event.orderId(), event.quantity(), result.available());
            events.publishEvent(new StockShortageEvent(event.orderId(), event.productId(),
                    event.quantity(), result.available()));
        }
    }
}
