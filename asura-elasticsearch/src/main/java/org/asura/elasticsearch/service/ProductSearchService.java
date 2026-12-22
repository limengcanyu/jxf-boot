package org.asura.elasticsearch.service;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.FieldValue;
import co.elastic.clients.elasticsearch._types.aggregations.Aggregate;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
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
import org.springframework.dao.DataAccessException;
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

    /**
     * ES 的 result window 上限：{@code from + size} 超过这个数，ES 直接抛
     * {@code result window is too large}。这里在发请求前就拦下来，返回 400 而不是 500。
     */
    static final int MAX_RESULT_WINDOW = 10_000;

    private final ElasticsearchOperations operations;
    private final ElasticsearchClient client;
    private final AsuraElasticsearchProperties properties;

    /** 写入并返回 ES 落库后的文档（带 _id）。 */
    public Product index(Product product) {
        return esCall("商品写入", () -> operations.save(product));
    }

    /**
     * 批量写入。
     *
     * <p>真实场景用 {@code BulkIngester} 攒批（按条数/大小/时间触发），不要一条条 {@code save}：
     * 每次写都是一次 HTTP 往返。</p>
     */
    public List<Product> indexAll(List<Product> products) {
        List<Product> saved = new ArrayList<>();
        esCall("批量写入", () -> operations.save(products)).forEach(saved::add);
        return saved;
    }

    public Product get(String id) {
        Product product = esCall("商品查询", () -> operations.get(id, Product.class));
        if (product == null) {
            throw new ProductNotFoundException(id);
        }
        return product;
    }

    public void delete(String id) {
        esRun("商品删除", () -> operations.delete(id, Product.class));
    }

    /**
     * 强制刷新索引。
     *
     * <p>ES 是近实时（默认 1 秒）的：写完立刻查可能查不到。生产不要在写路径上刷新，
     * 这里暴露出来给测试和“写完要立刻看到”的后台操作使用。</p>
     */
    public void refresh() {
        esRun("索引刷新", () -> operations.indexOps(Product.class).refresh());
    }

    /**
     * 搜索：关键词全文检索 + 结构化过滤 + 排序 + 高亮 + 分页。
     */
    public SearchPage<ProductHit> search(ProductSearchRequest request) {
        int page = request.page() == null ? 0 : request.page();
        int size = request.size() == null ? properties.defaultPageSize() : request.size();
        validateRange(request);
        validateWindow(page, size);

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

        NativeQuery query = builder.build();
        // timeout 之前只是个没人读的配置项：注释写着"超过就降级"，实际从不生效
        query.setTimeout(properties.requestTimeout());
        SearchHits<Product> hits = searchOrFail(query);
        List<ProductHit> content = hits.getSearchHits().stream()
                .map(hit -> new ProductHit(
                        ProductView.of(hit.getContent()),
                        flattenHighlights(hit.getHighlightFields()),
                        normalizeScore(hit.getScore())))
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
            Aggregate termsAgg = aggregation(response, "byCategory");
            if (termsAgg != null && termsAgg.isSterms()) {
                termsAgg.sterms().buckets().array()
                        .forEach(bucket -> byCategory.put(bucket.key().stringValue(), bucket.docCount()));
            }
            Aggregate avgAgg = aggregation(response, "avgPrice");
            // 空索引时 ES 的 avg 桶是 "value": null——直接拆箱就是 NPE（实测打 GET /api/products/stats
            // 回 500 "服务内部错误"）。同一个桶在别的版本上又可能给 NaN，两种都要接住。
            Double avgValue = avgAgg != null && avgAgg.isAvg() ? avgAgg.avg().value() : null;
            double averagePrice = (avgValue == null || avgValue.isNaN() || avgValue.isInfinite()) ? 0 : avgValue;
            return new CategoryStats(byCategory, averagePrice);
        } catch (IOException | ElasticsearchException | DataAccessException e) {
            // ES 客户端异常是 unchecked 的：只 catch IOException 的话，索引不存在 /
            // 集群拒绝请求都会漏成 500，而 README 承诺的是 503
            throw new ProductSearchException("聚合统计失败", e);
        }
    }

    /**
     * @param byCategory 分类 → 商品数
     * @param averagePrice 均价；没有文档时 ES 返回 NaN 或 null，这里归一成 0
     */
    public record CategoryStats(Map<String, Long> byCategory, double averagePrice) {
    }

    /**
     * 写路径上的 ES 异常同样要包成 {@link ProductSearchException}（→ 503）。
     *
     * <p>整改前只有 search/stats 包了：集群挂掉时 {@code POST /api/products} 与
     * {@code GET /api/products/{id}} 回 500 + Spring 默认错误体，调用方看到的是"服务崩了"，
     * 而 search 回的是 503 + "稍后重试"——同一台机器两种语义。</p>
     */
    private static <T> T esCall(String action, Supplier<T> call) {
        try {
            return call.get();
        } catch (ElasticsearchException | DataAccessException e) {
            throw new ProductSearchException(action + "失败", e);
        }
    }

    /** 无返回值的写操作。 */
    private static void esRun(String action, Runnable call) {
        try {
            call.run();
        } catch (ElasticsearchException | DataAccessException e) {
            throw new ProductSearchException(action + "失败", e);
        }
    }

    private static Aggregate aggregation(SearchResponse<Product> response, String name) {
        if (response.aggregations() == null) {
            return null;
        }
        return response.aggregations().get(name);
    }

    /**
     * 深翻页在发请求前拒绝。
     *
     * <p>ES 对 {@code from + size > 10000} 会抛 {@code result window is too large}，
     * 那是个 unchecked 异常，一路冒到 Spring 默认错误页就是 500——调用方以为服务挂了。
     * 用 {@code search_after} 才是深翻页的正解，这里至少先把语义说清楚。</p>
     */
    private void validateWindow(int page, int size) {
        long from = (long) page * size;
        if (from + size > MAX_RESULT_WINDOW) {
            throw new IllegalArgumentException(
                    "深翻页不支持：from + size 不能超过 " + MAX_RESULT_WINDOW
                            + "（page=" + page + "、size=" + size + "），请缩小筛选范围，或用 search_after 逐页取");
        }
    }

    /**
     * 把 ES 客户端的 unchecked 异常统一包成 {@link ProductSearchException}（→ 503）。
     *
     * <p>{@code operations.search} 抛的是 {@code DataAccessException} 或 co.elastic 的
     * {@code ElasticsearchException}，两者都不受检查，不包一层就变成 500 + 默认错误页。</p>
     */
    private SearchHits<Product> searchOrFail(org.springframework.data.elasticsearch.core.query.Query query) {
        try {
            return operations.search(query, Product.class);
        } catch (ElasticsearchException | DataAccessException e) {
            throw new ProductSearchException("商品检索失败", e);
        }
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

    /**
     * 按价格/时间排序时 ES 不算相关性得分，{@code getScore()} 返回 {@code Float.NaN}。
     *
     * <p>直接塞进响应的后果很具体：Jackson 把 NaN 序列化成字符串 {@code "score":"NaN"}，
     * 而 {@code ProductHit.score} 声明的是 {@code float}——前端按数字解析会直接报错。
     * 文档里承诺"按字段排序时这里是 0"，这里负责兑现。</p>
     */
    static float normalizeScore(float score) {
        return Float.isNaN(score) || Float.isInfinite(score) ? 0f : score;
    }

    private List<String> flattenHighlights(Map<String, List<String>> highlightFields) {
        if (highlightFields == null || highlightFields.isEmpty()) {
            return List.of();
        }
        return highlightFields.values().stream().flatMap(List::stream).toList();
    }
}