package org.asura.ddd.structure.inventory.infrastructure.persistence;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.asura.ddd.structure.inventory.domain.model.Inventory;
import org.asura.ddd.structure.shared.exception.ConflictException;
import org.asura.ddd.structure.shared.model.PageResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 库存仓储：插入/更新分流、乐观锁影响 0 行时 409、分页参数收敛。
 * <p>
 * Mapper 用 mock：这里验的是仓储自己的判断逻辑，真实 SQL 由 {@code OrderFlowIT} 在 MySQL 上跑。
 */
class InventoryRepositoryImplTest {

    private InventoryMapper mapper;
    private InventoryRepositoryImpl repository;

    @BeforeEach
    void setUp() {
        mapper = mock(InventoryMapper.class);
        repository = new InventoryRepositoryImpl(mapper);
    }

    @Test
    void findByProductIdMapsFirstRow() {
        when(mapper.selectList(any())).thenReturn(List.of(entity("i1")));

        Optional<Inventory> found = repository.findByProductId("p1");

        assertThat(found).isPresent();
        assertThat(found.get().id()).isEqualTo("i1");
    }

    @Test
    void findByProductIdReturnsEmptyWhenNoRow() {
        when(mapper.selectList(any())).thenReturn(List.of());

        assertThat(repository.findByProductId("p1")).isEmpty();
    }

    @Test
    void findByIdReturnsEmptyWhenMissing() {
        when(mapper.selectById("nope")).thenReturn(null);

        assertThat(repository.findById("nope")).isEmpty();
    }

    @Test
    void findByIdMapsRow() {
        when(mapper.selectById("i1")).thenReturn(entity("i1"));

        assertThat(repository.findById("i1")).get().extracting(Inventory::productId).isEqualTo("p1");
    }

    @Test
    void saveInsertsWhenRowIsAbsentAndStartsVersionAtOne() {
        when(mapper.selectById("i1")).thenReturn(null);

        Inventory saved = repository.save(inventory());

        assertThat(saved.id()).isEqualTo("i1");
        org.mockito.ArgumentCaptor<InventoryEntity> inserted =
                org.mockito.ArgumentCaptor.forClass(InventoryEntity.class);
        verify(mapper).insert(inserted.capture());
        assertThat(inserted.getValue().getId()).isEqualTo("i1");
        assertThat(inserted.getValue().getVersion()).isEqualTo(1L);
        assertThat(inserted.getValue().getQuantity()).isEqualTo(5);
    }

    @Test
    void saveUpdatesWhenRowExists() {
        InventoryEntity existing = entity("i1");
        // 既有行的名称与数量故意与内存对象不同：否则「没 copy」也能通过断言
        existing.setProductName("旧名称");
        existing.setQuantity(999);
        when(mapper.selectById("i1")).thenReturn(existing);
        when(mapper.updateById(any(InventoryEntity.class))).thenReturn(1);

        Inventory inventory = inventory();
        assertThat(repository.save(inventory)).isSameAs(inventory);

        org.mockito.ArgumentCaptor<InventoryEntity> updated =
                org.mockito.ArgumentCaptor.forClass(InventoryEntity.class);
        verify(mapper).updateById(updated.capture());
        assertThat(updated.getValue().getProductName()).isEqualTo("机械键盘");
        assertThat(updated.getValue().getQuantity()).isEqualTo(5);
    }

    @Test
    void saveReportsConflictWhenVersionDoesNotMatch() {
        when(mapper.selectById("i1")).thenReturn(entity("i1"));
        when(mapper.updateById(any(InventoryEntity.class))).thenReturn(0);

        assertThatThrownBy(() -> repository.save(inventory()))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("并发修改");
    }

    @Test
    void searchClampsPagingAndMapsRows() {
        Page<InventoryEntity> page = new Page<>(1, 1);
        page.setRecords(List.of(entity("i1")));
        page.setTotal(7);
        when(mapper.selectPage(any(), any())).thenReturn(page);

        PageResult<Inventory> result = repository.search(0, 1000);

        assertThat(result.items()).hasSize(1);
        assertThat(result.page()).isEqualTo(1);
        assertThat(result.size()).isEqualTo(1);
        assertThat(result.total()).isEqualTo(7);
    }

    private static InventoryEntity entity(String id) {
        InventoryEntity entity = new InventoryEntity();
        entity.setId(id);
        entity.setProductId("p1");
        entity.setProductName("机械键盘");
        entity.setUnitPrice(new BigDecimal("399.00"));
        entity.setQuantity(5);
        entity.setReservedQuantity(0);
        entity.setVersion(1L);
        entity.setCreatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        entity.setUpdatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        return entity;
    }

    private static Inventory inventory() {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        return Inventory.reconstruct("i1", "p1", "机械键盘", new BigDecimal("399.00"), 5, 0, now, now);
    }
}