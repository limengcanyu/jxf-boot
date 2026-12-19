package org.asura.ddd.structure.inventory.infrastructure.persistence.converter;

import org.asura.ddd.structure.inventory.domain.model.Inventory;
import org.asura.ddd.structure.inventory.infrastructure.persistence.InventoryEntity;

public final class InventoryConverter {

    private InventoryConverter() {
    }

    public static Inventory toDomain(InventoryEntity entity) {
        return Inventory.reconstruct(entity.getId(), entity.getProductId(), entity.getProductName(),
                entity.getUnitPrice(), entity.getQuantity(), entity.getReservedQuantity(),
                entity.getCreatedAt(), entity.getUpdatedAt());
    }

    public static InventoryEntity toNewEntity(Inventory inventory) {
        InventoryEntity entity = new InventoryEntity();
        entity.setId(inventory.id());
        entity.setVersion(1L);
        copy(inventory, entity);
        return entity;
    }

    public static void copy(Inventory inventory, InventoryEntity entity) {
        entity.setProductId(inventory.productId());
        entity.setProductName(inventory.productName());
        entity.setUnitPrice(inventory.unitPrice());
        entity.setQuantity(inventory.quantity());
        entity.setReservedQuantity(inventory.reservedQuantity());
        entity.setCreatedAt(inventory.createdAt());
        entity.setUpdatedAt(inventory.updatedAt());
    }
}
