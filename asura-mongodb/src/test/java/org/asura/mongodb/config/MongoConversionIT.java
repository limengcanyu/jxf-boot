package org.asura.mongodb.config;

import org.asura.mongodb.domain.Product;
import org.asura.mongodb.repository.ProductRepository;
import org.asura.test.container.AbstractMongoIntegrationTest;
import org.bson.Document;
import org.bson.types.Decimal128;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证落库形态：没有 {@code _class} 脏字段，金额是 Decimal128 而不是字符串/浮点。
 *
 * <p>这两点只能查原始 BSON 才能确认，用仓储查回来永远是"对的"。</p>
 */
@SpringBootTest
class MongoConversionIT extends AbstractMongoIntegrationTest {

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private MongoTemplate mongoTemplate;

    @BeforeEach
    void setUp() {
        productRepository.deleteAll();
    }

    @Test
    @DisplayName("文档不含 _class 字段")
    void shouldNotWriteClassField() {
        productRepository.save(new Product("键盘", "外设", new BigDecimal("199.00"), 10, List.of("hot")));

        Document raw = mongoTemplate.getCollection("product").find().first();
        assertThat(raw).isNotNull();
        assertThat(raw).doesNotContainKey("_class");
        assertThat(raw.getString("name")).isEqualTo("键盘");
    }

    @Test
    @DisplayName("BigDecimal 落库为 Decimal128，读回精度不丢")
    void shouldStorePriceAsDecimal128() {
        productRepository.save(new Product("显示器", "外设", new BigDecimal("1299.99"), 3, List.of()));

        Document raw = mongoTemplate.getCollection("product").find().first();
        assertThat(raw).isNotNull();
        assertThat(raw.get("price")).isInstanceOf(Decimal128.class);
        assertThat(((Decimal128) raw.get("price")).bigDecimalValue()).isEqualByComparingTo("1299.99");

        Product reloaded = productRepository.findAll().get(0);
        assertThat(reloaded.getPrice()).isEqualByComparingTo("1299.99");
    }

    @Test
    @DisplayName("乐观锁版本号随更新自增")
    void shouldIncreaseVersionOnUpdate() {
        Product saved = productRepository.save(new Product("鼠标", "外设", new BigDecimal("99.00"), 5, List.of()));
        Long firstVersion = saved.getVersion();

        saved.setStock(4);
        Product updated = productRepository.save(saved);

        assertThat(updated.getVersion()).isGreaterThan(firstVersion);
    }
}