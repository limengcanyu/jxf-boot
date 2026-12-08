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
 * 抛异常（例如商品不存在）时事件会停在发布注册表里等重投——商品被补上后自动重试成功，
 * 不用人工补数据。这是"事件不丢"的实际价值，而不只是一个名词。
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
