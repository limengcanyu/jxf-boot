package org.asura.liteflow.domain;

import java.math.BigDecimal;

/**
 * 商品库存快照。available 是当前可售数量。
 */
public record StockItem(String skuId, String name, BigDecimal unitPrice, int available) {

    public StockItem withAvailable(int newAvailable) {
        return new StockItem(skuId, name, unitPrice, newAvailable);
    }
}