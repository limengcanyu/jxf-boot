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
     * 尝试扣减库存。<b>任何失败都不抛异常</b>——"库存不足"、"商品不存在"、"数量非法"都是业务结果，
     * 抛异常会让调用方（事件监听器）把它们当成技术故障留在事件注册表里，订单永远停在 PENDING。
     * 只有真正的技术故障（连不上库等）才该向上冒泡，那才是需要重投的场景。
     */
    @Transactional
    public StockReservation tryReserve(long productId, int quantity) {
        if (quantity < 1) {
            // 先挡住非法数量，省一次注定影响 0 行的 UPDATE，也不让"可用 -5"这种文案进拒绝原因
            return StockReservation.shortage(0, "数量非法");
        }
        if (repository.decrease(productId, quantity) == 1) {
            return StockReservation.reserved(quantity);
        }
        return repository.findStock(productId)
                .map(available -> StockReservation.shortage(available, "库存不足"))
                .orElseGet(() -> StockReservation.shortage(0, "商品不存在"));
    }

    public ProductStockView require(long productId) {
        int stock = repository.findStock(productId)
                .orElseThrow(() -> new ProductNotFoundException(productId));
        String name = repository.findName(productId).orElseThrow(() -> new ProductNotFoundException(productId));
        return new ProductStockView(productId, name, stock);
    }
}
