package org.asura.liteflow.persist;

import org.asura.liteflow.domain.StockItem;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 库存存储（演示用内存实现）。
 * <p>
 * 扣减用 {@code synchronized} 保证"查-改"原子，但真实项目应下沉成一条带条件的 UPDATE：
 * {@code UPDATE stock SET available = available - ? WHERE sku_id = ? AND available >= ?}，
 * 靠数据库行锁和影响行数判断成败，而不是在应用里先查再改。
 */
@Component
public class InMemoryStockRepository {

    private final Map<String, StockItem> storage = new ConcurrentHashMap<>();

    public InMemoryStockRepository() {
        storage.put("SKU-1", new StockItem("SKU-1", "机械键盘", new BigDecimal("100.00"), 10));
        storage.put("SKU-2", new StockItem("SKU-2", "4K 显示器", new BigDecimal("3999.00"), 3));
        storage.put("SKU-3", new StockItem("SKU-3", "鼠标垫", new BigDecimal("50.00"), 0));
    }

    public Optional<StockItem> find(String skuId) {
        return Optional.ofNullable(storage.get(skuId));
    }

    public synchronized boolean deduct(String skuId, int quantity) {
        StockItem item = storage.get(skuId);
        if (item == null || item.available() < quantity) {
            return false;
        }
        storage.put(skuId, item.withAvailable(item.available() - quantity));
        return true;
    }

    public synchronized void restore(String skuId, int quantity) {
        StockItem item = storage.get(skuId);
        if (item == null) {
            return;
        }
        storage.put(skuId, item.withAvailable(item.available() + quantity));
    }

    /**
     * 测试用：把库存重置成初始状态，避免用例之间互相污染。
     */
    public synchronized void reset() {
        storage.put("SKU-1", new StockItem("SKU-1", "机械键盘", new BigDecimal("100.00"), 10));
        storage.put("SKU-2", new StockItem("SKU-2", "4K 显示器", new BigDecimal("3999.00"), 3));
        storage.put("SKU-3", new StockItem("SKU-3", "鼠标垫", new BigDecimal("50.00"), 0));
    }
}