package org.asura.elasticsearch.web;

import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.asura.elasticsearch.domain.Product;
import org.asura.elasticsearch.service.ProductSearchService;
import org.asura.elasticsearch.web.dto.IndexProductRequest;
import org.asura.elasticsearch.web.dto.ProductHit;
import org.asura.elasticsearch.web.dto.ProductSearchRequest;
import org.asura.elasticsearch.web.dto.ProductView;
import org.asura.elasticsearch.web.dto.SearchPage;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/products")
@RequiredArgsConstructor
public class ProductController {

    private final ProductSearchService productSearchService;

    /** 建索引（写一条文档）。ES 不是事务存储，这里只保证“写成功”，不保证立刻可查。 */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ProductView index(@Valid @RequestBody IndexProductRequest request) {
        Product product = Product.builder()
                .id(UUID.randomUUID().toString())
                .name(request.name())
                .description(request.description())
                .category(request.category())
                .tags(request.tags() == null ? List.of() : request.tags())
                .price(request.price())
                .stock(request.stock())
                .createdAt(Instant.now())
                .build();
        return ProductView.of(productSearchService.index(product));
    }

    @PostMapping("/search")
    public SearchPage<ProductHit> search(@Valid @RequestBody ProductSearchRequest request) {
        return productSearchService.search(request);
    }

    @GetMapping("/{id}")
    public ProductView get(@PathVariable String id) {
        return ProductView.of(productSearchService.get(id));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String id) {
        productSearchService.delete(id);
    }

    /** 分类聚合与均价，商品列表页的筛选面板就靠这个。 */
    @GetMapping("/stats")
    public ProductSearchService.CategoryStats stats() {
        return productSearchService.stats();
    }

    /**
     * 手动刷新索引。
     *
     * <p>只在验证/运维场景用：正常写入不需要刷新，ES 默认 1 秒内自己会可见。</p>
     */
    @PostMapping("/refresh")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void refresh() {
        productSearchService.refresh();
    }
}