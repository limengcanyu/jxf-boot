package org.asura.ddd.structure.inventory.domain.repository;

import org.asura.ddd.structure.inventory.domain.model.Inventory;
import org.asura.ddd.structure.shared.model.PageResult;

import java.util.Optional;

public interface InventoryRepository {

    Optional<Inventory> findByProductId(String productId);

    Optional<Inventory> findById(String id);

    Inventory save(Inventory inventory);

    PageResult<Inventory> search(int page, int size);
}
