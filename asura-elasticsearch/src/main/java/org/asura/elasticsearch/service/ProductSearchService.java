package org.asura.elasticsearch.service;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.FieldValue;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.asura.elasticsearch.config.AsuraElasticsearchProperties;
import org.asura.elasticsearch.domain.Product;
import org.asura.elasticsearch.exception.ProductNotFoundException;
import org.asura.elasticsearch.exception.ProductSearchException;
import org.asura.elasticsearch.web.dto.ProductHit;
import org.asura.elasticsearch.web.dto.ProductSearchRequest;
import org.asura.elasticsearch.web.dto.ProductView;
import org.asura.elasticsearch.web.dto.SearchPage;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.client.elc.NativeQueryBuilder;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.data.elasticsearch.core.query.HighlightQuery;
import org.springframework.data.elasticsearch.core.query.highlight.Highlight;
import org.springframework.data.elasticsearch.core.query.highlight.HighlightField;
import org.springframework.data.elasticsearch.core.query.highlight.HighlightParameters;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * 商品检索服务：写入、全文搜索（高亮/过滤/排序/分页）、聚合统计。
 *
 * <p>分层取舍：简单查询用 {@link ProductRepository} 的派生方法，复杂查询用 {@link NativeQuery}。
 * 不要为了“统一”把所有查询都塞进派生方法名里，也不要为了“灵活”连 {@code findById} 都手写 DSL。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProductSearchService {

    private final ElasticsearchOperations operations;
    private final ElasticsearchClient client;
    private final AsuraElasticsearchProperties properties;

    /** 写入并返回 ES 落库后的文档（带 _id）。 */
    public Product index(Product product) {
        return operations.save(product);
    }

    /**
     * 批量写入。
     *
     * <p>真实场景用 {@code BulkIngester} 攒批（按条数/大小/时间触发），不要一条条 {@code save}：
     * 每次写都是一次 HTTP 往返。</p>
     */
    public List<Product> indexAll(List<Product> products) {
        List<Product> saved = new ArrayList<>();
        operations.save(products).forEach(saved::add);
        return saved;
    }

    public Product get(String id) {
        Product product = operations.get(id, Product.class);
        if (product == null) {
            throw new ProductNotFoundException(id);
        }
        return product;
    }

    public void delete(String id) {
        operations.delete(id, Product.class);
    }

    /**
     * 强制刷新索引。
     *
     * <p>ES 是近实时（默认 1 秒）的：写完立刻查可能查不到。生产不要在写路径上刷新，
     * 这里暴露出来给测试和“写完要立刻看到”的后台操作使用。</p>
     */
    public void refresh() {
        operations.indexOps(Product.class).refresh();
    }

    /**
     * 搜索：关键词全文检索 + 结构化过滤 + 排序 + 高亮 + 分页。
     */
    public SearchPage<ProductHit> search(ProductSearchRequest request) {
        int page = request.page() == null ? 0 : request.page();
        int size = request.size() == null ? properties.defaultPageSize() : request.size();
        validateRange(request);

        NativeQueryBuilder builder = NativeQuery.builder()
                .withQuery(buildQuery(request))
                .withPageable(PageRequest.of(page, size))
                // 默认只统计到 10000 条，列表页显示总数必须是准的
                .withTrackTotalHits(true)
                .withHighlightQuery(highlightQuery());

        Sort sort = toSort(request.sort());
        if (sort != null) {
            builder.withSort(sort);
        }

        SearchHits<Product> hits = operations.search(builder.build(), Product.class);
        List<ProductHit> content = hits.getSearchHits().stream()
                .map(hit -> new ProductHit(
                        ProductView.of(hit.getContent()),
                        flattenHighlights(hit.getHighlightFields()),
                        hit.getScore()))
                .toList();
        return new SearchPage<>(content, hits.getTotalHits(), page, size);
    }

    /**
     * 聚合统计：每个分类的商品数 + 全站均价。
     *
     * <p>用底层的 {@code ElasticsearchClient}：聚合结果的结构（terms/avg 桶）是 ES 原生形态，
     * 走 Spring Data 的 {@code AggregationsContainer} 反而要多一层强转。</p>
     */
    public CategoryStats stats() {
        try {
            SearchResponse<Product> response = client.search(s -> s
                            // size=0：只要聚合结果，不要文档，省带宽
                            .index(Product.INDEX_NAME)
                            .size(0)
                            .aggregations("byCategory", a -> a.terms(t -> t.field("category").size(50)))
                            .aggregations("avgPrice", a -> a.avg(v -> v.field("price"))),
                    Product.class);

            Map<String, Long> byCategory = new LinkedHashMap<>();
            response.aggregations().get("byCategory").sterms().buckets().array()
                    .forEach(bucket -> byCategory.put(bucket.key().stringValue(), bucket.docCount()));
            double averagePrice = response.aggregations().get("avgPrice").avg().value();
            if (Double.isNaN(averagePrice)) {
                // 没有文档时 avg 桶的 value 是 NaN，JSON 序列化出来是 null，前端拿到会渲染成空白
                averagePrice = 0;
            }
            return new CategoryStats(byCategory, averagePrice);
        } catch (IOException e) {
            throw new ProductSearchException("聚合统计失败", e);
        }
    }

    /**
     * @param byCategory 分类 → 商品数
     * @param averagePrice 均价；没有文档时 ES 返回 NaN 或 null，这里归一成 0
     */
    public record CategoryStats(Map<String, Long> byCategory, double averagePrice) {
    }

    private void validateRange(ProductSearchRequest request) {
        if (request.minPrice() != null && request.maxPrice() != null
                && request.minPrice() > request.maxPrice()) {
            // 前端传反了就直接拒绝，别让 ES 执行一个永远为空的查询
            throw new IllegalArgumentException("minPrice 不能大于 maxPrice");
        }
    }

    /**
     * bool 查询：must 影响得分（关键词），filter 不影响得分且可缓存（分类/标签/价格）。
     */
    private Query buildQuery(ProductSearchRequest request) {
        return Query.of(q -> q.bool(bool -> {
            if (StringUtils.hasText(request.keyword())) {
                bool.must(m -> m.multiMatch(mm -> mm
                        .query(request.keyword())
                        // name 权重 x3：搜索结果里商品名命中比描述命中更重要
                        .fields("name^3", "description")
                        // 中文分词依赖安装的 analyzer，标准分词器会按字切；生产建议换 ik 并在此指定
                        .type(co.elastic.clients.elasticsearch._types.query_dsl.TextQueryType.BestFields)));
            }
            if (StringUtils.hasText(request.category())) {
                bool.filter(f -> f.term(t -> t.field("category").value(request.category())));
            }
            if (request.tags() != null && !request.tags().isEmpty()) {
                List<FieldValue> tagValues = request.tags().stream().map(FieldValue::of).toList();
                bool.filter(f -> f.terms(t -> t.field("tags").terms(tv -> tv.value(tagValues))));
            }
            if (request.minPrice() != null || request.maxPrice() != null) {
                bool.filter(f -> f.range(r -> r.number(n -> {
                    n.field("price");
                    if (request.minPrice() != null) {
                        n.gte(request.minPrice());
                    }
                    if (request.maxPrice() != null) {
                        n.lte(request.maxPrice());
                    }
                    return n;
                })));
            }
            return bool;
        }));
    }

    private HighlightQuery highlightQuery() {
        AsuraElasticsearchProperties.Highlight tags = properties.highlight();
        HighlightParameters parameters = HighlightParameters.builder()
                .withPreTags(tags.preTag())
                .withPostTags(tags.postTag())
                .withNumberOfFragments(1)
                .build();
        return new HighlightQuery(
                new Highlight(parameters, List.of(new HighlightField("name"), new HighlightField("description"))),
                Product.class);
    }

    private Sort toSort(ProductSearchRequest.SortOption option) {
        if (option == null) {
            return null;
        }
        return switch (option) {
            case RELEVANCE -> null;
            case PRICE_ASC -> Sort.by(Sort.Order.asc("price"));
            case PRICE_DESC -> Sort.by(Sort.Order.desc("price"));
            case NEWEST -> Sort.by(Sort.Order.desc("createdAt"));
        };
    }

    private List<String> flattenHighlights(Map<String, List<String>> highlightFields) {
        if (highlightFields == null || highlightFields.isEmpty()) {
            return List.of();
        }
        return highlightFields.values().stream().flatMap(List::stream).toList();
    }
}