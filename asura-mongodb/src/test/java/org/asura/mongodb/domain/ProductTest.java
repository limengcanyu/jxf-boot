package org.asura.mongodb.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 商品文档的字段语义。
 *
 * <p>看起来只是 getter/setter，但有两处会被序列化/反序列化直接依赖：
 * 构造器必须设 {@code createdAt}（不能等调用方记得），{@code version} 必须可由 Mongo 回填。
 */
class ProductTest {

    @Test
    @DisplayName("业务构造器：字段照传，createdAt 自动填、id/version 留空给数据库")
    void constructorFillsCreatedAtAndLeavesIdVersionEmpty() {
        Instant before = Instant.now();

        Product product = new Product("键盘", "外设", new BigDecimal("599.00"), 10, List.of("hot"));

        assertThat(product.getName()).isEqualTo("键盘");
        assertThat(product.getCategory()).isEqualTo("外设");
        assertThat(product.getPrice()).isEqualByComparingTo("599.00");
        assertThat(product.getStock()).isEqualTo(10);
        assertThat(product.getTags()).containsExactly("hot");
        assertThat(product.getCreatedAt()).isAfterOrEqualTo(before);
        assertThat(product.getId()).isNull();
        assertThat(product.getVersion()).isNull();
    }

    @Test
    @DisplayName("无参构造 + setter 能完整还原（Mongo 反序列化走这条路，version 由驱动回填）")
    void settersRestoreAllFields() {
        Product product = new Product();
        Instant created = Instant.parse("2026-01-01T00:00:00Z");

        product.setId("p-1");
        product.setName("椅子");
        product.setCategory("家具");
        product.setPrice(new BigDecimal("1899.00"));
        product.setStock(3);
        product.setTags(List.of("ergonomic"));
        product.setCreatedAt(created);
        product.setVersion(7L);

        assertThat(product.getId()).isEqualTo("p-1");
        assertThat(product.getName()).isEqualTo("椅子");
        assertThat(product.getCategory()).isEqualTo("家具");
        assertThat(product.getPrice()).isEqualByComparingTo("1899.00");
        assertThat(product.getStock()).isEqualTo(3);
        assertThat(product.getTags()).containsExactly("ergonomic");
        assertThat(product.getCreatedAt()).isEqualTo(created);
        assertThat(product.getVersion()).isEqualTo(7L);
    }

    @Test
    @DisplayName("@Version 是 Long 而不是 long：新建文档时版本必须为 null，否则乐观锁会误判")
    void versionIsNullableObjectType() {
        Product product = new Product();

        assertThat(product.getVersion()).isNull();
        product.setVersion(1L);
        assertThat(product.getVersion()).isEqualTo(1L);
    }
}