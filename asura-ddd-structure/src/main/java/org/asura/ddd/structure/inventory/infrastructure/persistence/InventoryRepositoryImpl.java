package org.asura.ddd.structure.inventory.infrastructure.persistence;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.asura.ddd.structure.inventory.domain.model.Inventory;
import org.asura.ddd.structure.inventory.domain.repository.InventoryRepository;
import org.asura.ddd.structure.inventory.infrastructure.persistence.converter.InventoryConverter;
import org.asura.ddd.structure.shared.exception.ConflictException;
import org.asura.ddd.structure.shared.model.PageResult;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * 库存仓储实现。
 * <p>
 * "占用 / 释放 / 确认发货"都是"读出聚合 → 调领域方法 → 写回"，因此并发下必须靠乐观锁兜底：
 * 两个人同时给同一个商品占用库存，后写的那次会因版本不匹配而影响 0 行，直接 409。
 */
@Repository
public class InventoryRepositoryImpl implements InventoryRepository {

    private final InventoryMapper inventoryMapper;

    public InventoryRepositoryImpl(InventoryMapper inventoryMapper) {
        this.inventoryMapper = inventoryMapper;
    }

    @Override
    public Optional<Inventory> findByProductId(String productId) {
        return inventoryMapper.selectList(Wrappers.<InventoryEntity>lambdaQuery()
                        .eq(InventoryEntity::getProductId, productId))
                .stream().findFirst().map(InventoryConverter::toDomain);
    }

    @Override
    public Optional<Inventory> findById(String id) {
        return Optional.ofNullable(inventoryMapper.selectById(id)).map(InventoryConverter::toDomain);
    }

    @Override
    public Inventory save(Inventory inventory) {
        InventoryEntity existing = inventoryMapper.selectById(inventory.id());
        if (existing == null) {
            inventoryMapper.insert(InventoryConverter.toNewEntity(inventory));
            return inventory;
        }
        InventoryConverter.copy(inventory, existing);
        if (inventoryMapper.updateById(existing) == 0) {
            throw new ConflictException("库存已被并发修改，请重试：" + inventory.productId());
        }
        return inventory;
    }

    @Override
    public PageResult<Inventory> search(int page, int size) {
        Page<InventoryEntity> request = new Page<>(Math.max(page, 1), Math.min(Math.max(size, 1), 200));
        Page<InventoryEntity> result = inventoryMapper.selectPage(request,
                Wrappers.<InventoryEntity>lambdaQuery().orderByAsc(InventoryEntity::getProductId));
        return new PageResult<>(result.getRecords().stream().map(InventoryConverter::toDomain).toList(),
                (int) result.getCurrent(), (int) result.getSize(), result.getTotal());
    }
}
