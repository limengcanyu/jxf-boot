package org.asura.liteflow.service;

import org.asura.liteflow.domain.StockItem;
import org.asura.liteflow.persist.InMemoryStockRepository;
import org.asura.liteflow.exception.InsufficientStockException;
import org.asura.liteflow.exception.InvalidOrderException;
import org.springframework.stereotype.Service;

/**
 * 库存服务：校验商品是否存在、扣减、补偿（回滚）。
 */
@Service
public class StockService {

    private final InMemoryStockRepository stockRepository;

    public StockService(InMemoryStockRepository stockRepository) {
        this.stockRepository = stockRepository;
    }

    public StockItem requireStock(String skuId) {
        return stockRepository.find(skuId)
                .orElseThrow(() -> new InvalidOrderException("商品不存在：" + skuId));
    }

    /**
     * 扣减库存，失败抛 {@link InsufficientStockException}（409，让调用方知道是"现在不行"而不是"参数错"）。
     */
    public StockItem deduct(String skuId, int quantity) {
        // 负数会让 "available - quantity" 把库存加上去（仓储层只判 available < quantity）
        if (quantity <= 0) {
            throw new InvalidOrderException("购买数量必须大于 0：" + quantity);
        }
        StockItem item = requireStock(skuId);
        if (!stockRepository.deduct(skuId, quantity)) {
            throw new InsufficientStockException(skuId, quantity, item.available());
        }
        return item;
    }

    public void restore(String skuId, int quantity) {
        stockRepository.restore(skuId, quantity);
    }
}