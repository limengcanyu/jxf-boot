package org.asura.elasticsearch.web.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;

/**
 * 搜索请求。
 *
 * <p>分页条数有上限（{@code @Max(100)}）：没上限的 {@code size} 是最常见的把自己拖垮的方式，
 * 一次 {@code size=10000} 就够 ES 报 {@code result window is too large}。</p>
 *
 * <p>{@code keyword} 为空时不走全文检索，只按过滤条件查 —— 这是列表页和搜索页共用一个接口的做法。</p>
 */
public record ProductSearchRequest(
        String keyword,
        String category,
        List<String> tags,
        Double minPrice,
        Double maxPrice,
        SortOption sort,
        @Min(0) Integer page,
        @Min(1) @Max(100) Integer size) {

    public enum SortOption {
        /** 按相关性（_score），有关键词时的默认值 */
        RELEVANCE,
        PRICE_ASC,
        PRICE_DESC,
        NEWEST
    }
}