package org.asura.mongodb.web;

import jakarta.validation.Valid;
import org.asura.mongodb.domain.Product;
import org.asura.mongodb.dto.CreateProductRequest;
import org.asura.mongodb.service.InventoryService;
import org.asura.mongodb.service.ProductService;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/mongo/products")
public class ProductController {

    private final ProductService productService;
    private final InventoryService inventoryService;

    public ProductController(ProductService productService, InventoryService inventoryService) {
        this.productService = productService;
        this.inventoryService = inventoryService;
    }

    /**
     * 创建成功是 201（资源由服务端生成 id），原来回 200。
     *
     * <p>入参是 {@link CreateProductRequest} 而不是 {@code Product}：实体上的 {@code version}
     * 被客户端写成 9 会让 save 走 update 路径、定位不到 id 直接 500（实测），
     * {@code createdAt} 也能被伪造成任意时间。</p>
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Product create(@Valid @RequestBody CreateProductRequest request) {
        return productService.create(request.toProduct());
    }

    @GetMapping("/{id}")
    public Product get(@PathVariable String id) {
        return productService.get(id);
    }

    @GetMapping
    public Page<Product> search(@RequestParam(required = false) String category,
                                @RequestParam(required = false) BigDecimal minPrice,
                                @RequestParam(defaultValue = "0") int page,
                                @RequestParam(defaultValue = "10") int size) {
        return productService.search(category, minPrice, page, size);
    }

    @GetMapping("/tags/{tag}")
    public List<Product> byTag(@PathVariable String tag) {
        return productService.findByTag(tag);
    }

    @GetMapping("/stats")
    public List<ProductService.CategoryStats> stats() {
        return productService.statsByCategory();
    }

    /** 跨文档事务：目标不存在或库存不足都会整体回滚。 */
    @PostMapping("/transfer")
    public Map<String, Object> transfer(@RequestParam String fromId,
                                        @RequestParam String toId,
                                        @RequestParam int quantity) {
        inventoryService.transfer(fromId, toId, quantity);
        return Map.of("from", fromId, "to", toId, "quantity", quantity, "success", true);
    }
}