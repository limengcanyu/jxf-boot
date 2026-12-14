package org.asura.ddd.structure.inventory.web;

import org.asura.ddd.structure.inventory.application.InventoryService;
import org.asura.ddd.structure.inventory.domain.model.Inventory;
import org.asura.ddd.structure.inventory.web.dto.CreateStockRequest;
import org.asura.ddd.structure.inventory.web.dto.InventoryResponse;
import org.asura.ddd.structure.inventory.web.dto.RestockRequest;
import org.asura.ddd.structure.shared.model.PageResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 库存接口：请求体到命令的翻译、视图字段（含 available）的正确性。 */
class InventoryControllerTest {

    private InventoryService service;
    private InventoryController controller;

    @BeforeEach
    void setUp() {
        service = mock(InventoryService.class);
        controller = new InventoryController(service);
    }

    @Test
    void createMapsRequestToCommandAndReturnsView() {
        when(service.create(any())).thenReturn(inventory(5, 0));

        InventoryResponse response = controller.create(new CreateStockRequest("p1", "机械键盘",
                new BigDecimal("399.00"), 5));

        assertThat(response.productId()).isEqualTo("p1");
        assertThat(response.quantity()).isEqualTo(5);
        assertThat(response.available()).isEqualTo(5);
        verify(service).create(org.mockito.ArgumentMatchers.argThat(command ->
                command.productId().equals("p1")
                        && command.productName().equals("机械键盘")
                        && command.quantity() == 5));
    }

    @Test
    void getReturnsViewOfRequiredInventory() {
        when(service.require("p1")).thenReturn(inventory(5, 2));

        InventoryResponse response = controller.get("p1");

        assertThat(response.reservedQuantity()).isEqualTo(2);
        assertThat(response.available()).isEqualTo(3);
    }

    @Test
    void searchMapsEveryItem() {
        when(service.search(1, 20)).thenReturn(new PageResult<>(List.of(inventory(5, 0)), 1, 20, 1));

        PageResult<InventoryResponse> page = controller.search(1, 20);

        assertThat(page.items()).hasSize(1);
        assertThat(page.total()).isEqualTo(1);
    }

    @Test
    void restockPassesAmountThrough() {
        when(service.restock("p1", 3)).thenReturn(inventory(8, 0));

        assertThat(controller.restock("p1", new RestockRequest(3)).quantity()).isEqualTo(8);
        verify(service).restock("p1", 3);
    }

    private static Inventory inventory(int quantity, int reserved) {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        return Inventory.reconstruct("i1", "p1", "机械键盘", new BigDecimal("399.00"),
                quantity, reserved, now, now);
    }
}