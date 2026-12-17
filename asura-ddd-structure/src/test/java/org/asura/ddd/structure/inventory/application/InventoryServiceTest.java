package org.asura.ddd.structure.inventory.application;

import org.asura.ddd.structure.inventory.api.InventoryApi;
import org.asura.ddd.structure.inventory.application.dto.CreateStockCommand;
import org.asura.ddd.structure.inventory.domain.exception.InsufficientStockException;
import org.asura.ddd.structure.inventory.domain.exception.ProductNotFoundException;
import org.asura.ddd.structure.inventory.domain.model.Inventory;
import org.asura.ddd.structure.inventory.domain.repository.InventoryRepository;
import org.asura.ddd.structure.shared.exception.ConflictException;
import org.asura.ddd.structure.shared.model.PageResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

/**
 * 库存应用服务：用例编排正确，且"找不到商品"与"库存不足"分别落到 404 / 409。
 */
class InventoryServiceTest {

    private InventoryRepository repository;
    private InventoryService service;

    @BeforeEach
    void setUp() {
        repository = mock(InventoryRepository.class);
        service = new InventoryService(repository);
        when(repository.save(any(Inventory.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void concurrentCreateOnSameProductIsMappedToConflict() {
        when(repository.findByProductId("p9")).thenReturn(Optional.empty());
        // 两个请求都查到"没有"，唯一索引只放一个过
        doThrow(new DuplicateKeyException("Duplicate entry 'p9' for key 't_inventory.product_id'"))
                .when(repository).save(any(Inventory.class));

        assertThatThrownBy(() -> service.create(new CreateStockCommand("p9", "机械键盘",
                new BigDecimal("399.00"), 5)))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("p9");
    }

    @Test
    void createStoresNewInventory() {
        when(repository.findByProductId("p9")).thenReturn(Optional.empty());

        Inventory created = service.create(new CreateStockCommand("p9", "机械键盘",
                new BigDecimal("399.00"), 5));

        assertThat(created.productId()).isEqualTo("p9");
        assertThat(created.quantity()).isEqualTo(5);
        assertThat(created.reservedQuantity()).isZero();
        verify(repository).save(created);
    }

    @Test
    void createRejectsDuplicateProduct() {
        when(repository.findByProductId("p1")).thenReturn(Optional.of(inventory(5, 0)));

        assertThatThrownBy(() -> service.create(new CreateStockCommand("p1", "机械键盘",
                new BigDecimal("399.00"), 5)))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("已有库存记录");
        verify(repository, never()).save(any());
    }

    @Test
    void restockAddsToStoredQuantity() {
        Inventory stored = inventory(5, 0);
        when(repository.findByProductId("p1")).thenReturn(Optional.of(stored));

        Inventory restocked = service.restock("p1", 3);

        assertThat(restocked.quantity()).isEqualTo(8);
        verify(repository).save(stored);
    }

    @Test
    void requireThrows404WhenProductIsMissing() {
        when(repository.findByProductId("nope")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.require("nope"))
                .isInstanceOf(ProductNotFoundException.class)
                .hasMessageContaining("nope");
        assertThatThrownBy(() -> service.restock("nope", 1))
                .isInstanceOf(ProductNotFoundException.class);
    }

    @Test
    void searchPassesPagingThrough() {
        PageResult<Inventory> page = new PageResult<>(List.of(inventory(1, 0)), 1, 20, 1);
        when(repository.search(1, 20)).thenReturn(page);

        assertThat(service.search(1, 20)).isSameAs(page);
    }

    @Test
    void requireProductReturnsOnlyScalarsAndPrice() {
        when(repository.findByProductId("p1")).thenReturn(Optional.of(inventory(5, 0)));

        InventoryApi.ProductSnapshot snapshot = service.requireProduct("p1");

        assertThat(snapshot.productId()).isEqualTo("p1");
        assertThat(snapshot.name()).isEqualTo("机械键盘");
        assertThat(snapshot.unitPrice()).isEqualByComparingTo("399.00");
    }

    @Test
    void reserveReleasesAndConfirmShipmentGoThroughTheAggregate() {
        Inventory reserved = inventory(10, 0);
        when(repository.findByProductId("p1")).thenReturn(Optional.of(reserved));

        service.reserve("p1", 4);
        assertThat(reserved.reservedQuantity()).isEqualTo(4);

        service.confirmShipment("p1", 3);
        assertThat(reserved.quantity()).isEqualTo(7);
        assertThat(reserved.reservedQuantity()).isEqualTo(1);

        service.release("p1", 1);
        assertThat(reserved.reservedQuantity()).isZero();

        ArgumentCaptor<Inventory> saved = ArgumentCaptor.forClass(Inventory.class);
        verify(repository, org.mockito.Mockito.times(3)).save(saved.capture());
        assertThat(saved.getAllValues()).hasSize(3);
    }

    @Test
    void reserveStopsWhenStockIsNotEnough() {
        when(repository.findByProductId("p1")).thenReturn(Optional.of(inventory(1, 0)));

        assertThatThrownBy(() -> service.reserve("p1", 5))
                .isInstanceOf(InsufficientStockException.class)
                .hasMessageContaining("可用 1");
        verify(repository, never()).save(any());
    }

    private static Inventory inventory(int quantity, int reserved) {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        return Inventory.reconstruct("i1", "p1", "机械键盘", new BigDecimal("399.00"),
                quantity, reserved, now, now);
    }
}