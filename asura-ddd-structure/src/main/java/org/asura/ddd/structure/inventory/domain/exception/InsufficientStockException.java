package org.asura.ddd.structure.inventory.domain.exception;

import org.asura.ddd.structure.shared.exception.ConflictException;

/**
 * 库存不足，409。
 * <p>
 * 带上"需要多少、可用多少"：调用方据此才能决定是改数量重试还是放弃，
 * 只回"库存不足"等于让人去翻日志。
 */
public class InsufficientStockException extends ConflictException {

    public InsufficientStockException(String productId, int requested, int available) {
        super("商品 %s 库存不足：需要 %d，可用 %d".formatted(productId, requested, available));
    }

    @Override
    public String title() {
        return "库存不足";
    }
}
