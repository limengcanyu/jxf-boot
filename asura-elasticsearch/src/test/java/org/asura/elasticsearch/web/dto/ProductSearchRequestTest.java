package org.asura.elasticsearch.web.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 排序参数的解析约定。
 *
 * <p>枚举默认按 {@code valueOf} 严格匹配，前端传 {@code price_asc} 会得到一条
 * {@code not one of the values} 的 400——既没说是哪个字段，也没给可选值。
 * 这里钉住"大小写不敏感 + 拼错时给全可选值"。
 */
class ProductSearchRequestTest {

    @Test
    @DisplayName("大小写与首尾空格都能解析")
    void caseInsensitive() {
        assertThat(ProductSearchRequest.SortOption.from("price_asc"))
                .isEqualTo(ProductSearchRequest.SortOption.PRICE_ASC);
        assertThat(ProductSearchRequest.SortOption.from(" Newest "))
                .isEqualTo(ProductSearchRequest.SortOption.NEWEST);
    }

    @Test
    @DisplayName("不传 / 空串 / 全空白都当没传，返回 null 由调用方决定默认排序")
    void blankMeansAbsent() {
        assertThat(ProductSearchRequest.SortOption.from(null)).isNull();
        assertThat(ProductSearchRequest.SortOption.from("")).isNull();
        assertThat(ProductSearchRequest.SortOption.from("   ")).isNull();
    }

    @Test
    @DisplayName("拼错时把可选值列全，别只说「不合法」")
    void unknownListsOptions() {
        assertThatThrownBy(() -> ProductSearchRequest.SortOption.from("cheap"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("PRICE_ASC")
                .hasMessageContaining("cheap");
    }
}
