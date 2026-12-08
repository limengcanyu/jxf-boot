package org.asura.ddd.structure.inventory.web.dto;

import org.asura.ddd.structure.inventory.domain.model.Inventory;

import java.math.BigDecimal;

/** 库存视图：同时给出实有、占用与可用三个数，前端不用自己算。 */
public record InventoryResponse(String productId, String productName, BigDecimal unitPrice,
                                int quantity, int reservedQuantity, int available) {

    public static InventoryResponse from(Inventory inventory) {
        return new InventoryResponse(inventory.productId(), inventory.productName(), inventory.unitPrice(),
                inventory.quantity(), inventory.reservedQuantity(), inventory.available());
    }
}
