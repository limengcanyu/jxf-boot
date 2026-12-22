package org.asura.mongodb.service;

import org.asura.mongodb.domain.Product;
import org.asura.mongodb.exception.ProductNotFoundException;
import org.asura.mongodb.repository.ProductRepository;
import org.bson.Document;
import org.bson.types.Decimal128;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationResults;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * 商品读写：派生查询、分页、聚合统计。
 *
 * <p>复杂聚合用 {@link MongoTemplate} + {@link Aggregation} 拼，比在 Repository 方法名里
 * 堆条件可读得多，也方便加 {@code explain} 排查索引。</p>
 */
@Service
public class ProductService {

    /** 名称上限：200 个字符足够表达一个 SKU 名，再长就是脏数据（也是 @Indexed 键的负担）。 */
    static final int NAME_MAX_LENGTH = 200;

    /** 分类上限，与 DTO 上的 {@code @Size(max = 64)} 对齐。 */
    static final int CATEGORY_MAX_LENGTH = 64;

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
        if (product == null) {
            throw new IllegalArgumentException("商品内容不能为空");
        }
        // trim 放在服务层：HTTP 入口走 DTO 已经 trim 过，但从别处（定时任务、消息消费者）直接调进来时
        // 没有 DTO 这一层，而 "  键盘  " 与 "键盘" 在 @Indexed 眼里是两个值
        product.setName(normalise(product.getName()));
        product.setCategory(normalise(product.getCategory()));

        // 名称是 @Indexed 字段，允许落 null 会得到一个"搜不到、也没法按名字补"的脏文档
        if (product.getName() == null) {
            throw new IllegalArgumentException("商品名称不能为空");
        }
        if (product.getName().length() > NAME_MAX_LENGTH) {
            throw new IllegalArgumentException("商品名称不能超过 " + NAME_MAX_LENGTH + " 个字符");
        }
        if (product.getCategory() != null && product.getCategory().length() > CATEGORY_MAX_LENGTH) {
            throw new IllegalArgumentException("分类不能超过 " + CATEGORY_MAX_LENGTH + " 个字符");
        }
        if (product.getPrice() == null || product.getPrice().signum() <= 0) {
            throw new IllegalArgumentException("价格必须大于 0");
        }
        if (product.getStock() < 0) {
            throw new IllegalArgumentException("库存不能为负数");
        }
        product.setTags(normaliseTags(product.getTags()));

        // 三个服务端字段一律重置，不看请求里给了什么：
        // id 交给 Mongo（ASSIGN_OBJECT_ID），version 交给 @Version（非空会被当成"已存在的文档"走 update，
        // 而 id 又是 null，save 定位不到就抛异常——实测传一个 version:9 就能把创建接口打成 500），
        // createdAt 是审计时间，由服务端定
        product.setId(null);
        product.setVersion(null);
        product.setCreatedAt(Instant.now());
        return productRepository.save(product);
    }

    /** trim 到 null：空串和全空白都当"没填"，而不是当成一个值参与索引与去重。 */
    private static String normalise(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** 标签归一：null 合并成空列表，去掉 null 与空白元素，其余 trim。 */
    private static List<String> normaliseTags(List<String> tags) {
        if (tags == null) {
            return List.of();
        }
        return tags.stream().filter(t -> t != null && !t.isBlank()).map(String::trim).toList();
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
}