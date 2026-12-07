package org.asura.mongodb.domain;

import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * 商品文档。
 *
 * <p>{@code @Version} 是 MongoDB 的乐观锁：更新时带版本号，版本不匹配会抛
 * {@code OptimisticLockingFailureException}，避免并发覆盖。多人同时改库存时必须有。</p>
 */
@Document(collection = "product")
@CompoundIndex(name = "idx_category_price", def = "{'category': 1, 'price': -1}")
public class Product {

    @Id
    private String id;

    @Indexed
    private String name;

    private String category;

    /** 金额用 BigDecimal，落库转 Decimal128（见 MongoConfig）。 */
    private BigDecimal price;

    private int stock;

    private List<String> tags;

    private Instant createdAt;

    @Version
    private Long version;

    public Product() {
    }

    public Product(String name, String category, BigDecimal price, int stock, List<String> tags) {
        this.name = name;
        this.category = category;
        this.price = price;
        this.stock = stock;
        this.tags = tags;
        this.createdAt = Instant.now();
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public void setPrice(BigDecimal price) {
        this.price = price;
    }

    public int getStock() {
        return stock;
    }

    public void setStock(int stock) {
        this.stock = stock;
    }

    public List<String> getTags() {
        return tags;
    }

    public void setTags(List<String> tags) {
        this.tags = tags;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }
}