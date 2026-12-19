package org.asura.elasticsearch.web.dto;

import java.time.Instant;
import java.util.List;
import org.asura.elasticsearch.domain.Product;

/**
 * 对外返回的商品视图。
 *
 * <p>不直接把领域对象丢出去：ES 文档里有大量内部字段（_score、_version、mapping 相关），
 * 而且以后加字段时不该自动暴露给前端。</p>
 */
public record ProductView(
        String id,
        String name,
        String description,
        String category,
        List<String> tags,
        double price,
        int stock,
        Instant createdAt) {

    public static ProductView of(Product product) {
        return new ProductView(
                product.getId(),
                product.getName(),
                product.getDescription(),
                product.getCategory(),
                product.getTags() == null ? List.of() : List.copyOf(product.getTags()),
                product.getPrice(),
                product.getStock(),
                product.getCreatedAt());
    }
}