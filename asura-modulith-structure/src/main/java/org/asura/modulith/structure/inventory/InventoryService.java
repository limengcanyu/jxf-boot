package org.asura.modulith.structure.inventory;

import org.asura.modulith.structure.inventory.dto.ProductStockView;
import org.asura.modulith.structure.shared.exception.ProductNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 库存扣减。业务规则只有一条：够就扣，不够就说清楚差多少。
 */
@Service
public class InventoryService {

    private final InventoryRepository repository;

    public InventoryService(InventoryRepository repository) {
        this.repository = repository;
    }

    /**
     * 尝试扣减库存。失败不抛异常——"库存不足"是正常业务结果，
     * 抛异常会让调用方（事件监听器）把整条消息当成故障重试。
     */
    @Transactional
    public StockReservation tryReserve(long productId, int quantity) {
        if (repository.decrease(productId, quantity) == 1) {
            return new StockReservation(true, quantity);
        }
        int available = repository.findStock(productId)
                .orElseThrow(() -> new ProductNotFoundException(productId));
        return new StockReservation(false, available);
    }

    public ProductStockView require(long productId) {
        int stock = repository.findStock(productId)
                .orElseThrow(() -> new ProductNotFoundException(productId));
        String name = repository.findName(productId).orElseThrow(() -> new ProductNotFoundException(productId));
        return new ProductStockView(productId, name, stock);
    }
}
