package org.asura.ddd.structure.inventory.application.dto;

import java.math.BigDecimal;

/** 新建商品库存命令。 */
public record CreateStockCommand(String productId, String productName, BigDecimal unitPrice, int quantity) {
}
