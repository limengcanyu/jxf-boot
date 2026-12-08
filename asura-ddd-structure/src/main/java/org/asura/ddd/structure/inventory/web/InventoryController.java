package org.asura.ddd.structure.inventory.web;

import jakarta.validation.Valid;
import org.asura.ddd.structure.inventory.application.InventoryService;
import org.asura.ddd.structure.inventory.application.dto.CreateStockCommand;
import org.asura.ddd.structure.inventory.domain.model.Inventory;
import org.asura.ddd.structure.inventory.web.dto.CreateStockRequest;
import org.asura.ddd.structure.inventory.web.dto.InventoryResponse;
import org.asura.ddd.structure.inventory.web.dto.RestockRequest;
import org.asura.ddd.structure.shared.model.PageResult;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/inventory")
public class InventoryController {

    private final InventoryService inventoryService;

    public InventoryController(InventoryService inventoryService) {
        this.inventoryService = inventoryService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public InventoryResponse create(@Valid @RequestBody CreateStockRequest request) {
        Inventory inventory = inventoryService.create(new CreateStockCommand(request.productId(),
                request.productName(), request.unitPrice(), request.quantity()));
        return InventoryResponse.from(inventory);
    }

    @GetMapping("/{productId}")
    public InventoryResponse get(@PathVariable String productId) {
        return InventoryResponse.from(inventoryService.require(productId));
    }

    @GetMapping
    public PageResult<InventoryResponse> search(@RequestParam(defaultValue = "1") int page,
                                                @RequestParam(defaultValue = "20") int size) {
        return inventoryService.search(page, size).map(InventoryResponse::from);
    }

    @PostMapping("/{productId}/restock")
    public InventoryResponse restock(@PathVariable String productId, @Valid @RequestBody RestockRequest request) {
        return InventoryResponse.from(inventoryService.restock(productId, request.amount()));
    }
}
