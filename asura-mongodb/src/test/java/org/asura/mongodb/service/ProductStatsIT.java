package org.asura.mongodb.service;

import org.asura.mongodb.domain.Product;
import org.asura.mongodb.exception.ProductNotFoundException;
import org.asura.mongodb.repository.ProductRepository;
import org.asura.test.container.AbstractMongoIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class ProductStatsIT extends AbstractMongoIntegrationTest {

    @Autowired
    private ProductService productService;

    @Autowired
    private ProductRepository productRepository;

    @BeforeEach
    void setUp() {
        productRepository.deleteAll();
    }

    @Test
    @DisplayName("按分类聚合：数量、库存合计、均价，按库存倒序")
    void shouldAggregateByCategory() {
        productRepository.saveAll(List.of(
                new Product("A", "外设", new BigDecimal("100.00"), 10, List.of()),
                new Product("B", "外设", new BigDecimal("300.00"), 20, List.of()),
                new Product("C", "家具", new BigDecimal("900.00"), 5, List.of())));

        List<ProductService.CategoryStats> stats = productService.statsByCategory();

        assertThat(stats).hasSize(2);
        ProductService.CategoryStats peripherals = stats.get(0);
        assertThat(peripherals.category()).isEqualTo("外设");
        assertThat(peripherals.productCount()).isEqualTo(2);
        assertThat(peripherals.totalStock()).isEqualTo(30);
        assertThat(peripherals.avgPrice()).isEqualByComparingTo("200.00");

        assertThat(stats.get(1).category()).isEqualTo("家具");
    }

    @Test
    @DisplayName("空集合返回空统计而不是抛异常")
    void shouldReturnEmptyStats() {
        assertThat(productService.statsByCategory()).isEmpty();
    }

    @Test
    @DisplayName("查询不存在的商品抛 404 语义异常")
    void shouldThrowWhenMissing() {
        assertThatThrownBy(() -> productService.get("not-exists"))
                .isInstanceOf(ProductNotFoundException.class);
    }
}