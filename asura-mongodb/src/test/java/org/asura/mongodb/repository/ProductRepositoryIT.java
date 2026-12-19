package org.asura.mongodb.repository;

import org.asura.mongodb.domain.Product;
import org.asura.test.container.AbstractMongoIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 真实 MongoDB（副本集容器）上的仓储行为：写入、分页、条件过滤、标签查询。
 */
@SpringBootTest
class ProductRepositoryIT extends AbstractMongoIntegrationTest {

    @Autowired
    private ProductRepository productRepository;

    @BeforeEach
    void setUp() {
        productRepository.deleteAll();
    }

    @Test
    @DisplayName("保存后可按 id 查询，创建时间与版本号被填充")
    void shouldSaveAndFind() {
        Product saved = productRepository.save(new Product("机械键盘", "外设",
                new BigDecimal("399.00"), 20, List.of("hot", "gaming")));

        assertThat(saved.getId()).isNotBlank();
        assertThat(saved.getVersion()).isNotNull();

        Product found = productRepository.findById(saved.getId()).orElseThrow();
        assertThat(found.getName()).isEqualTo("机械键盘");
        assertThat(found.getPrice()).isEqualByComparingTo("399.00");
        assertThat(found.getTags()).containsExactly("hot", "gaming");
        assertThat(found.getCreatedAt()).isNotNull();
    }

    @Test
    @DisplayName("分页 + 价格过滤，结果按价格倒序")
    void shouldPageAndFilterByPrice() {
        productRepository.saveAll(List.of(
                new Product("A", "外设", new BigDecimal("100.00"), 1, List.of()),
                new Product("B", "外设", new BigDecimal("300.00"), 1, List.of()),
                new Product("C", "外设", new BigDecimal("500.00"), 1, List.of()),
                new Product("D", "家具", new BigDecimal("900.00"), 1, List.of())));

        Page<Product> page = productRepository.findByCategoryAndPriceGreaterThanEqual(
                "外设", new BigDecimal("200.00"),
                PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "price")));

        assertThat(page.getTotalElements()).isEqualTo(2);
        assertThat(page.getContent()).extracting(Product::getName).containsExactly("C", "B");
    }

    @Test
    @DisplayName("只按最低价过滤：不传分类也要真的筛掉低价商品")
    void shouldFilterByPriceWithoutCategory() {
        productRepository.saveAll(List.of(
                new Product("便宜", "外设", new BigDecimal("99.00"), 1, List.of()),
                new Product("中档", "外设", new BigDecimal("500.00"), 1, List.of()),
                new Product("昂贵", "家具", new BigDecimal("1200.00"), 1, List.of())));

        Page<Product> page = productRepository.findByPriceGreaterThanEqual(
                new BigDecimal("500.00"),
                PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "price")));

        assertThat(page.getTotalElements()).isEqualTo(2);
        assertThat(page.getContent()).extracting(Product::getName).containsExactly("昂贵", "中档");
    }

    @Test
    @DisplayName("按标签查询与按分类计数")
    void shouldQueryByTagAndCount() {
        productRepository.saveAll(List.of(
                new Product("A", "外设", new BigDecimal("10.00"), 1, List.of("hot")),
                new Product("B", "外设", new BigDecimal("20.00"), 1, List.of("hot", "new")),
                new Product("C", "家具", new BigDecimal("30.00"), 1, List.of())));

        assertThat(productRepository.findByTagsContaining("hot"))
                .extracting(Product::getName)
                .containsExactlyInAnyOrder("A", "B");
        assertThat(productRepository.countByCategory("外设")).isEqualTo(2);
    }
}