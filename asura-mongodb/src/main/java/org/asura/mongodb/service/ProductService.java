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

    /**
     * 新建商品。
     *
     * <p>库存与价格在这里拒绝越界：文档本身是可变 POJO，没法用紧凑构造器拦；
     * 而负库存一旦落库，{@code InventoryService} 的"库存不足"检查对它就永久失效了
     * （负数永远小于任何转移量，但也不会抛错，业务上等于凭空造货）。</p>
     */
    public Product create(Product product) {
        if (product.getPrice() == null || product.getPrice().signum() <= 0) {
            throw new IllegalArgumentException("价格必须大于 0");
        }
        if (product.getStock() < 0) {
            throw new IllegalArgumentException("库存不能为负数");
        }
        product.setId(null);
        return productRepository.save(product);
    }

    public Product get(String id) {
        return productRepository.findById(id).orElseThrow(() -> new ProductNotFoundException(id));
    }

    /**
     * 分页查询：{@code category} 与 {@code minPrice} 各自独立生效，都为空时返回全部，按价格倒序。
     *
     * <p>两个条件是"与"关系而不是"分类优先"：只传 {@code minPrice} 也必须真的按价格过滤。
     * 早期实现里分类为空就直接 {@code findAll}，把 {@code minPrice} 静默吞掉了——
     * {@code /products?minPrice=500} 会返回全部商品，页面上看不出任何异常。</p>
     */
    public Page<Product> search(String category, BigDecimal minPrice, int page, int size) {
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(size, 1), 100),
                Sort.by(Sort.Direction.DESC, "price"));
        boolean hasCategory = category != null && !category.isBlank();
        if (!hasCategory && minPrice == null) {
            return productRepository.findAll(pageable);
        }
        if (!hasCategory) {
            return productRepository.findByPriceGreaterThanEqual(minPrice, pageable);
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

        // 集合名从 @Document 推导：硬编码 "product" 时改注解不会报错，只会让统计静默返回空
        AggregationResults<Document> results = mongoTemplate.aggregate(aggregation, Product.class, Document.class);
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