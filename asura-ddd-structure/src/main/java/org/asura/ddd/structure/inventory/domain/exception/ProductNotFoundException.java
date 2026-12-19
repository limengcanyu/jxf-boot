package org.asura.ddd.structure.inventory.domain.exception;

import org.asura.ddd.structure.shared.exception.ResourceNotFoundException;

public class ProductNotFoundException extends ResourceNotFoundException {

    public ProductNotFoundException(String productId) {
        super("商品不存在：" + productId);
    }
}
