package org.asura.modulith.structure.shared.exception;

/**
 * 商品不存在 → 404。
 */
public class ProductNotFoundException extends RuntimeException {

    public ProductNotFoundException(long productId) {
        super("商品不存在：" + productId);
    }
}
