package org.asura.ddd.structure.inventory.application;

import org.asura.ddd.structure.inventory.api.InventoryApi;
import org.asura.ddd.structure.inventory.application.dto.CreateStockCommand;
import org.asura.ddd.structure.inventory.domain.exception.ProductNotFoundException;
import org.asura.ddd.structure.inventory.domain.model.Inventory;
import org.asura.ddd.structure.inventory.domain.repository.InventoryRepository;
import org.asura.ddd.structure.shared.exception.ConflictException;
import org.asura.ddd.structure.shared.model.PageResult;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 库存应用服务：既提供管理端用例，也是订单模块眼里的 {@link InventoryApi}。
 * <p>
 * 所有"读—改—存"都包在同一个事务里，调用方（订单应用服务）再用自己的事务把它们串起来，
 * 于是"锁库存 + 落订单"是一个原子动作，不会出现订单建好了库存没锁住。
 */
@Service
public class InventoryService implements InventoryApi {

    private final InventoryRepository inventoryRepository;

    public InventoryService(InventoryRepository inventoryRepository) {
        this.inventoryRepository = inventoryRepository;
    }

    @Transactional
    public Inventory create(CreateStockCommand command) {
        inventoryRepository.findByProductId(command.productId()).ifPresent(existing -> {
            throw new ConflictException("该商品已有库存记录：" + command.productId());
        });
        Inventory inventory = Inventory.create(command.productId(), command.productName(),
                command.unitPrice(), command.quantity());
        try {
            return inventoryRepository.save(inventory);
        } catch (DuplicateKeyException e) {
            // 上面的 findByProductId 与 insert 之间有窗口：并发建档时唯一索引只放一个过，
            // 不接住这个异常，第二个请求就是 500（product_id 上有 UNIQUE）。
            throw new ConflictException("该商品已有库存记录：" + command.productId());
        }
    }

    @Transactional
    public Inventory restock(String productId, int amount) {
        Inventory inventory = require(productId);
        inventory.restock(amount);
        return inventoryRepository.save(inventory);
    }

    @Transactional(readOnly = true)
    public Inventory require(String productId) {
        return inventoryRepository.findByProductId(productId)
                .orElseThrow(() -> new ProductNotFoundException(productId));
    }

    @Transactional(readOnly = true)
    public PageResult<Inventory> search(int page, int size) {
        return inventoryRepository.search(page, size);
    }

    @Override
    @Transactional(readOnly = true)
    public ProductSnapshot requireProduct(String productId) {
        Inventory inventory = require(productId);
        return new ProductSnapshot(inventory.productId(), inventory.productName(), inventory.unitPrice());
    }

    @Override
    @Transactional
    public void reserve(String productId, int quantity) {
        Inventory inventory = require(productId);
        inventory.reserve(quantity);
        inventoryRepository.save(inventory);
    }

    @Override
    @Transactional
    public void release(String productId, int quantity) {
        Inventory inventory = require(productId);
        inventory.release(quantity);
        inventoryRepository.save(inventory);
    }

    @Override
    @Transactional
    public void confirmShipment(String productId, int quantity) {
        Inventory inventory = require(productId);
        inventory.confirmShipment(quantity);
        inventoryRepository.save(inventory);
    }
}
