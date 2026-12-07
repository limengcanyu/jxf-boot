package org.asura.mongodb.service;

import org.asura.mongodb.domain.Product;
import org.asura.mongodb.repository.ProductRepository;
import org.bson.Document;
import org.bson.types.Decimal128;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationResults;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.ResponseStatus;

import java.math.BigDecimal;
import java.util.List;

/**
 * 商品读写：派生查询、分页、聚合统计。
 *
 * <p>复杂聚合用 {@link MongoTemplate} + {@link Aggregation} 拼，比在 Repository 方法名里
 * 堆条件可读得多，也方便加 {@code explain} 排查索引。</p>
 */
@Service
public class ProductService {

    private final ProductRepository productRepository;
    private final MongoTemplate mongoTemplate;

    public ProductService(ProductRepository productRepository, MongoTemplate mongoTemplate) {
        this.productRepository = productRepository;
        this.mongoTemplate = mongoTemplate;
    }

    public Product create(Product product) {
        product.setId(null);
        return productRepository.save(product);
    }

    public Product get(String id) {
        return productRepository.findById(id).orElseThrow(() -> new ProductNotFoundException(id));
    }

    /** 分页查询：category 可空，minPrice 可空，按价格倒序。 */
    public Page<Product> search(String category, BigDecimal minPrice, int page, int size) {
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(size, 1), 100),
                Sort.by(Sort.Direction.DESC, "price"));
        if (category == null || category.isBlank()) {
            return productRepository.findAll(pageable);
        }
        if (minPrice == null) {
            return productRepository.findByCategory(category, pageable);
        }
        return productRepository.findByCategoryAndPriceGreaterThanEqual(category, minPrice, pageable);
    }

    public List<Product> findByTag(String tag) {
        return productRepository.findByTagsContaining(tag);
    }

    /** 按分类聚合：商品数、库存合计、均价，按库存倒序。 */
    public List<CategoryStats> statsByCategory() {
        Aggregation aggregation = Aggregation.newAggregation(
                Aggregation.group("category")
                        .count().as("productCount")
                        .sum("stock").as("totalStock")
                        .avg("price").as("avgPrice"),
                Aggregation.sort(Sort.Direction.DESC, "totalStock"));

        AggregationResults<Document> results = mongoTemplate.aggregate(aggregation, "product", Document.class);
        return results.getMappedResults().stream()
                .map(doc -> new CategoryStats(
                        doc.getString("_id"),
                        ((Number) doc.get("productCount")).longValue(),
                        ((Number) doc.get("totalStock")).longValue(),
                        toBigDecimal(doc.get("avgPrice"))))
                .toList();
    }

    /** $avg 对 Decimal128 返回 Decimal128，对 Double 返回 Double，两种都要处理。 */
    private BigDecimal toBigDecimal(Object value) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        if (value instanceof Decimal128 decimal128) {
            return decimal128.bigDecimalValue();
        }
        if (value instanceof BigDecimal bigDecimal) {
            return bigDecimal;
        }
        return BigDecimal.valueOf(((Number) value).doubleValue());
    }

    public record CategoryStats(String category, long productCount, long totalStock, BigDecimal avgPrice) {
    }

    @ResponseStatus(HttpStatus.NOT_FOUND)
    public static class ProductNotFoundException extends RuntimeException {
        public ProductNotFoundException(String id) {
            super("商品不存在: " + id);
        }
    }
}