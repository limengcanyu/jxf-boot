package org.asura.elasticsearch.web.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import java.util.Locale;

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
        NEWEST;

        /**
         * 大小写不敏感地解析排序方式。
         *
         * <p>枚举默认按 {@code valueOf} 严格匹配：{@code "price_asc"} 会得到
         * {@code Cannot deserialize ... not one of the values}，一条 400 却不告诉调用方可选值。
         * 其它模块的 {@code sortDir} 早就对大小写不敏感，这里保持一致；拼错时抛
         * {@link IllegalArgumentException}，由 {@code ApiExceptionHandler} 原样翻成 400。</p>
         */
        @JsonCreator
        public static SortOption from(String raw) {
            if (raw == null || raw.isBlank()) {
                return null;
            }
            try {
                return valueOf(raw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(
                        "sort 只能是 RELEVANCE / PRICE_ASC / PRICE_DESC / NEWEST，当前收到: " + raw);
            }
        }
    }
}