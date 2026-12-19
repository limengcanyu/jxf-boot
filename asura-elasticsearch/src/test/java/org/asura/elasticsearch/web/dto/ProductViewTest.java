package org.asura.elasticsearch.web.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.asura.elasticsearch.domain.Product;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 领域对象 → 对外视图的转换。
 *
 * <p>只有一条真实约束：ES 里老文档的 {@code tags} 可能是 null（早期没写这个字段），
 * 视图必须给空列表而不是把 null 透出去——前端 {@code .length} 会直接炸。</p>
 */
class ProductViewTest {

    @Test
    @DisplayName("tags 为 null 时给空列表，其余字段原样带出")
    void nullTagsBecomeEmptyList() {
        Product product = new Product();
        product.setId("p1");
        product.setName("机械键盘");
        product.setCategory("外设");
        product.setTags(null);
        product.setPrice(599);
        product.setStock(3);
        product.setCreatedAt(Instant.parse("2026-01-01T00:00:00Z"));

        ProductView view = ProductView.of(product);

        assertThat(view.tags()).isEmpty();
        assertThat(view.id()).isEqualTo("p1");
        assertThat(view.price()).isEqualTo(599);
    }
}