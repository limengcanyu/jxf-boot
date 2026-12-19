package org.asura.modulith.structure.inventory.dto;

/**
 * 商品库存视图。
 */
public record ProductStockView(long productId, String name, int stock) {
}
