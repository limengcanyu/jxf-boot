package org.asura.elasticsearch.service;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.aggregations.Aggregate;
import co.elastic.clients.elasticsearch._types.aggregations.AvgAggregate;
import co.elastic.clients.elasticsearch._types.aggregations.Buckets;
import co.elastic.clients.elasticsearch._types.aggregations.StringTermsAggregate;
import co.elastic.clients.elasticsearch._types.aggregations.StringTermsBucket;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import org.asura.elasticsearch.config.AsuraElasticsearchProperties;
import org.asura.elasticsearch.domain.Product;
import org.asura.elasticsearch.exception.ProductNotFoundException;
import org.asura.elasticsearch.exception.ProductSearchException;
import org.asura.elasticsearch.web.dto.ProductHit;
import org.asura.elasticsearch.web.dto.ProductSearchRequest;
import org.asura.elasticsearch.web.dto.SearchPage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Sort;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.data.elasticsearch.core.query.Query;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 商品检索服务，不连 ES。
 *
 * <p>重点在搜索这一层：分页默认值、价格区间反了要拒、排序映射、高亮打平、以及聚合的异常包装。
 * 这些逻辑错了，ES 照样返回 200，只是结果不对——比报错更难发现。
 */
class ProductSearchServiceTest {

    private final ElasticsearchOperations operations = mock(ElasticsearchOperations.class);
    private final ElasticsearchClient client = mock(ElasticsearchClient.class);
    private final AsuraElasticsearchProperties properties = new AsuraElasticsearchProperties(
            new AsuraElasticsearchProperties.Highlight("<em>", "</em>"), 10, Duration.ofSeconds(3));

    private final ProductSearchService service = new ProductSearchService(operations, client, properties);

    private static Product product(String id, String name) {
        Product p = new Product();
        p.setId(id);
        p.setName(name);
        p.setCategory("phone");
        p.setPrice(1999.0);
        p.setStock(3);
        p.setTags(List.of("新品"));
        p.setCreatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        return p;
    }

    private static ProductSearchRequest request(Integer page, Integer size, ProductSearchRequest.SortOption sort) {
        return new ProductSearchRequest(null, null, null, null, null, sort, page, size);
    }

    @SuppressWarnings("unchecked")
    private static SearchHits<Product> hitsOf(SearchHit<Product>... items) {
        SearchHits<Product> hits = mock(SearchHits.class);
        when(hits.getSearchHits()).thenReturn(List.of(items));
        when(hits.getTotalHits()).thenReturn((long) items.length);
        return hits;
    }

    @Test
    @DisplayName("写入返回 ES 落库后的文档")
    void indexDelegatesToSave() {
        Product p = product("p1", "手机");
        when(operations.save(p)).thenReturn(p);

        assertThat(service.index(p)).isSameAs(p);
    }

    @Test
    @DisplayName("批量写入把 Iterable 收成 List")
    void indexAllCollects() {
        Product a = product("p1", "手机");
        Product b = product("p2", "耳机");
        when(operations.save(List.of(a, b))).thenReturn(List.of(a, b));

        assertThat(service.indexAll(List.of(a, b))).containsExactly(a, b);
    }

    @Test
    @DisplayName("查不到抛 ProductNotFoundException，而不是返回 null 让上层空指针")
    void getMissingThrows() {
        when(operations.get("nope", Product.class)).thenReturn(null);

        assertThatThrownBy(() -> service.get("nope"))
                .isInstanceOf(ProductNotFoundException.class)
                .hasMessageContaining("nope");
    }

    @Test
    @DisplayName("ES 挂了：写入/读取/删除/刷新都包成 ProductSearchException（503），不是裸的 500")
    void writePathFailuresBecome503() {
        // 集群不可用时 operations 抛的是不受检查的 DataAccessException
        org.springframework.dao.DataAccessException down =
                new org.springframework.dao.DataAccessResourceFailureException("cluster down");
        IndexOperations indexOps = mock(IndexOperations.class);
        when(operations.indexOps(Product.class)).thenReturn(indexOps);
        when(operations.save(any(Product.class))).thenThrow(down);
        when(operations.get("p1", Product.class)).thenThrow(down);
        org.mockito.Mockito.doThrow(down).when(operations).delete("p1", Product.class);
        org.mockito.Mockito.doThrow(down).when(indexOps).refresh();

        assertThatThrownBy(() -> service.index(product("p1", "手机")))
                .isInstanceOf(ProductSearchException.class)
                .hasMessageContaining("商品写入");
        assertThatThrownBy(() -> service.get("p1"))
                .isInstanceOf(ProductSearchException.class)
                .hasMessageContaining("商品查询");
        assertThatThrownBy(() -> service.delete("p1"))
                .isInstanceOf(ProductSearchException.class)
                .hasMessageContaining("商品删除");
        assertThatThrownBy(() -> service.refresh())
                .isInstanceOf(ProductSearchException.class)
                .hasMessageContaining("索引刷新");
    }

    @Test
    @DisplayName("ES 客户端自己的 ElasticsearchException 也一样包成 ProductSearchException")
    void elasticsearchClientExceptionAlsoWrapped() {
        co.elastic.clients.elasticsearch._types.ElasticsearchException esException =
                mock(co.elastic.clients.elasticsearch._types.ElasticsearchException.class);
        IndexOperations indexOps = mock(IndexOperations.class);
        when(operations.indexOps(Product.class)).thenReturn(indexOps);
        when(operations.save(any(Product.class))).thenThrow(esException);
        org.mockito.Mockito.doThrow(esException).when(indexOps).refresh();

        assertThatThrownBy(() -> service.index(product("p1", "手机")))
                .isInstanceOf(ProductSearchException.class);
        assertThatThrownBy(() -> service.refresh())
                .isInstanceOf(ProductSearchException.class);
    }

    @Test
    @DisplayName("删除与刷新直接落到 operations")
    void deleteAndRefresh() {
        IndexOperations indexOps = mock(IndexOperations.class);
        when(operations.indexOps(Product.class)).thenReturn(indexOps);

        service.delete("p1");
        service.refresh();

        verify(operations).delete("p1", Product.class);
        verify(indexOps).refresh();
    }

    @Test
    @DisplayName("没传 size 用配置里的默认条数，页码从 0 起")
    @SuppressWarnings("unchecked")
    void searchUsesDefaultPageSize() {
        SearchHits<Product> hits = hitsOf();
        when(operations.search(any(Query.class), eq(Product.class))).thenReturn(hits);

        SearchPage<ProductHit> page = service.search(request(null, null, null));

        assertThat(page.size()).isEqualTo(10);
        assertThat(page.page()).isZero();
        assertThat(page.content()).isEmpty();
    }

    /** co.elastic 的异常没有单参构造器，只能按真实形态造一个：endpoint + ErrorResponse。 */
    private static co.elastic.clients.elasticsearch._types.ElasticsearchException indexNotFound() {
        return new co.elastic.clients.elasticsearch._types.ElasticsearchException(
                "search",
                co.elastic.clients.elasticsearch._types.ErrorResponse.of(r -> r
                        .status(404)
                        .error(e -> e.type("index_not_found_exception").reason("no such index [asura-products]"))));
    }

    @Test
    @DisplayName("单次查询带上配置的超时：这个配置以前只写在 yaml 里没人读")
    @SuppressWarnings("unchecked")
    void searchAppliesConfiguredTimeout() {
        SearchHits<Product> hits = hitsOf();
        when(operations.search(any(Query.class), eq(Product.class))).thenReturn(hits);
        ArgumentCaptor<Query> captor = ArgumentCaptor.forClass(Query.class);

        service.search(request(0, 10, null));

        verify(operations).search(captor.capture(), eq(Product.class));
        assertThat(captor.getValue().getTimeout()).isEqualTo(Duration.ofSeconds(3));
    }

    @Test
    @DisplayName("深翻页（from + size > 10000）在发请求前就拒绝，返回 400 而不是 ES 的 500")
    void rejectsDeepPaging() {
        ProductSearchRequest deep = new ProductSearchRequest(
                null, null, null, null, null, null, 100, 100);

        assertThatThrownBy(() -> service.search(deep))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("10000");
        // 还没到 ES 就被挡下了：request window 错误以前是 unchecked 异常冒成 500
        verify(operations, org.mockito.Mockito.never()).search(any(Query.class), eq(Product.class));
    }

    @Test
    @DisplayName("第 99 页 × 100 条刚好顶到 10000，仍放行（边界不能误伤）")
    @SuppressWarnings("unchecked")
    void allowsWindowRightAtLimit() {
        SearchHits<Product> hits = hitsOf();
        when(operations.search(any(Query.class), eq(Product.class))).thenReturn(hits);

        assertThat(service.search(new ProductSearchRequest(
                null, null, null, null, null, null, 99, 100)).content()).isEmpty();
    }

    @Test
    @DisplayName("ES 抛 unchecked 异常（DataAccessException）时包成 ProductSearchException → 503")
    @SuppressWarnings("unchecked")
    void searchWrapsDataAccessFailure() {
        when(operations.search(any(Query.class), eq(Product.class)))
                .thenThrow(new org.springframework.dao.DataAccessResourceFailureException("es down"));

        assertThatThrownBy(() -> service.search(request(0, 10, null)))
                .isInstanceOf(ProductSearchException.class)
                .hasMessageContaining("商品检索失败")
                .hasCauseInstanceOf(org.springframework.dao.DataAccessResourceFailureException.class);
    }

    @Test
    @DisplayName("ES 客户端自己的 ElasticsearchException 同样包成 ProductSearchException")
    @SuppressWarnings("unchecked")
    void searchWrapsElasticsearchException() {
        when(operations.search(any(Query.class), eq(Product.class)))
                .thenThrow(indexNotFound());

        assertThatThrownBy(() -> service.search(request(0, 10, null)))
                .isInstanceOf(ProductSearchException.class)
                .hasMessageContaining("商品检索失败");
    }

    @Test
    @DisplayName("聚合桶类型不是 terms/avg 时给空结果，不硬转 ClassCastException")
    @SuppressWarnings("unchecked")
    void statsIgnoresUnexpectedAggregateTypes() throws IOException {
        Aggregate wrongKind = mock(Aggregate.class);
        when(wrongKind.isSterms()).thenReturn(false);
        when(wrongKind.isAvg()).thenReturn(false);

        SearchResponse<Product> response = mock(SearchResponse.class);
        when(response.aggregations()).thenReturn(Map.of("byCategory", wrongKind, "avgPrice", wrongKind));
        when(client.search(any(Function.class), eq(Product.class))).thenReturn(response);

        ProductSearchService.CategoryStats stats = service.stats();

        assertThat(stats.byCategory()).isEmpty();
        assertThat(stats.averagePrice()).isZero();
    }

    @Test
    @DisplayName("聚合响应里没有对应桶时给空结果，不 NPE")
    @SuppressWarnings("unchecked")
    void statsToleratesMissingAggregations() throws IOException {
        SearchResponse<Product> response = mock(SearchResponse.class);
        when(response.aggregations()).thenReturn(Map.of());
        when(client.search(any(Function.class), eq(Product.class))).thenReturn(response);

        ProductSearchService.CategoryStats stats = service.stats();

        assertThat(stats.byCategory()).isEmpty();
        assertThat(stats.averagePrice()).isZero();
    }

    @Test
    @DisplayName("聚合请求被集群拒绝（unchecked）也包成 ProductSearchException")
    @SuppressWarnings("unchecked")
    void statsWrapsElasticsearchException() throws IOException {
        when(client.search(any(Function.class), eq(Product.class)))
                .thenThrow(indexNotFound());

        assertThatThrownBy(() -> service.stats())
                .isInstanceOf(ProductSearchException.class)
                .hasMessageContaining("聚合统计失败");
    }

    @Test
    @DisplayName("聚合响应整体为 null（连 aggregations 都没返回）时同样给空结果")
    @SuppressWarnings("unchecked")
    void statsToleratesNullAggregations() throws IOException {
        SearchResponse<Product> response = mock(SearchResponse.class);
        when(response.aggregations()).thenReturn(null);
        when(client.search(any(Function.class), eq(Product.class))).thenReturn(response);

        ProductSearchService.CategoryStats stats = service.stats();

        assertThat(stats.byCategory()).isEmpty();
        assertThat(stats.averagePrice()).isZero();
    }

    @Test
    @DisplayName("均价是 Infinity（极端脏数据）时也归一成 0，别把 Infinity 发给前端")
    @SuppressWarnings("unchecked")
    void statsNormalizesInfiniteAverage() throws IOException {
        StringTermsAggregate terms = mock(StringTermsAggregate.class);
        @SuppressWarnings("unchecked")
        Buckets<StringTermsBucket> empty = mock(Buckets.class);
        when(empty.array()).thenReturn(List.of());
        when(terms.buckets()).thenReturn(empty);
        AvgAggregate avg = mock(AvgAggregate.class);
        when(avg.value()).thenReturn(Double.POSITIVE_INFINITY);
        Aggregate termsAgg = mock(Aggregate.class);
        when(termsAgg.isSterms()).thenReturn(true);
        when(termsAgg.sterms()).thenReturn(terms);
        Aggregate avgAgg = mock(Aggregate.class);
        when(avgAgg.isAvg()).thenReturn(true);
        when(avgAgg.avg()).thenReturn(avg);
        SearchResponse<Product> response = mock(SearchResponse.class);
        when(response.aggregations()).thenReturn(Map.of("byCategory", termsAgg, "avgPrice", avgAgg));
        when(client.search(any(Function.class), eq(Product.class))).thenReturn(response);

        assertThat(service.stats().averagePrice()).isZero();
    }

    @Test
    @DisplayName("命中对象连高亮字段都给 null 时返回空列表")
    @SuppressWarnings("unchecked")
    void searchWithNullHighlightFieldsGivesEmptyList() {
        SearchHit<Product> hit = mock(SearchHit.class);
        when(hit.getContent()).thenReturn(product("p1", "手机"));
        when(hit.getHighlightFields()).thenReturn(null);
        SearchHits<Product> hits = hitsOf(hit);
        when(operations.search(any(Query.class), eq(Product.class))).thenReturn(hits);

        assertThat(service.search(request(0, 10, null)).content().get(0).highlights()).isEmpty();
    }

    @Test
    @DisplayName("高亮查询真的挂到 ES 请求上：前后缀来自配置，字段是 name + description")
    @SuppressWarnings("unchecked")
    void searchCarriesHighlightQuery() {
        SearchHits<Product> hits = hitsOf();
        when(operations.search(any(Query.class), eq(Product.class))).thenReturn(hits);

        service.search(request(0, 10, null));

        ArgumentCaptor<Query> captor = ArgumentCaptor.forClass(Query.class);
        verify(operations).search(captor.capture(), eq(Product.class));
        // 返回 null 时 ES 只会返回纯文本、前端高亮整块消失——而 search 照样 200
        var highlightQuery = captor.getValue().getHighlightQuery();
        assertThat(highlightQuery).isPresent();
        var highlight = highlightQuery.orElseThrow().getHighlight();
        assertThat(highlight.getParameters().getPreTags()).containsExactly("<em>");
        assertThat(highlight.getParameters().getPostTags()).containsExactly("</em>");
        assertThat(highlight.getParameters().getNumberOfFragments()).isEqualTo(1);
        assertThat(highlight.getFields()).extracting(field -> field.getName())
                .containsExactly("name", "description");
    }

    @Test
    @DisplayName("minPrice == maxPrice 是合法区间（正好一个价），不能顺手拒掉")
    void acceptsSinglePriceRange() {
        SearchHits<Product> hits = hitsOf();
        when(operations.search(any(Query.class), eq(Product.class))).thenReturn(hits);

        ProductSearchRequest same = new ProductSearchRequest(
                null, null, null, 10.0, 10.0, null, 0, 10);

        assertThat(service.search(same).content()).isEmpty();
        verify(operations).search(any(Query.class), eq(Product.class));
    }

    @Test
    @DisplayName("minPrice > maxPrice 直接拒绝，不让 ES 跑一个永远空的查询")
    void rejectsInvertedPriceRange() {
        ProductSearchRequest bad = new ProductSearchRequest(
                null, null, null, 100.0, 10.0, null, 0, 10);

        assertThatThrownBy(() -> service.search(bad))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("minPrice");
    }

    @Test
    @DisplayName("命中映射成 ProductView，高亮片段打平，得分原样带出")
    @SuppressWarnings("unchecked")
    void searchMapsHits() {
        SearchHit<Product> hit = mock(SearchHit.class);
        when(hit.getContent()).thenReturn(product("p1", "手机"));
        when(hit.getHighlightFields()).thenReturn(Map.of(
                "name", List.of("<em>手机</em>"),
                "description", List.of("一款<em>手机</em>")));
        when(hit.getScore()).thenReturn(1.5f);
        SearchHits<Product> hits = hitsOf(hit);
        when(operations.search(any(Query.class), eq(Product.class))).thenReturn(hits);

        SearchPage<ProductHit> page = service.search(request(0, 10, ProductSearchRequest.SortOption.RELEVANCE));

        assertThat(page.content()).hasSize(1);
        ProductHit row = page.content().get(0);
        assertThat(row.product().id()).isEqualTo("p1");
        assertThat(row.product().tags()).containsExactly("新品");
        assertThat(row.highlights()).containsExactlyInAnyOrder("<em>手机</em>", "一款<em>手机</em>");
        assertThat(row.score()).isEqualTo(1.5f);
        assertThat(page.total()).isEqualTo(1);
    }

    @Test
    @DisplayName("按价格排序时 ES 给 NaN 得分：归一成 0，别让 JSON 里出现字符串 \"NaN\"")
    void nanScoreBecomesZero() {
        Product p = product("p1", "手机");
        SearchHit<Product> hit = mock(SearchHit.class);
        when(hit.getContent()).thenReturn(p);
        when(hit.getScore()).thenReturn(Float.NaN);
        SearchHits<Product> hits = hitsOf(hit);
        when(operations.search(any(Query.class), eq(Product.class))).thenReturn(hits);

        SearchPage<ProductHit> page = service.search(
                new ProductSearchRequest(null, null, null, null, null,
                        ProductSearchRequest.SortOption.PRICE_ASC, 0, 10));

        assertThat(page.content()).singleElement()
                .extracting(ProductHit::score)
                .isEqualTo(0f);
        assertThat(ProductSearchService.normalizeScore(Float.POSITIVE_INFINITY)).isZero();
    }

    @Test
    @DisplayName("没有高亮字段时给空列表，不给 null")
    @SuppressWarnings("unchecked")
    void searchWithoutHighlightsGivesEmptyList() {
        SearchHit<Product> hit = mock(SearchHit.class);
        when(hit.getContent()).thenReturn(product("p1", "手机"));
        when(hit.getHighlightFields()).thenReturn(Map.of());
        SearchHits<Product> hits = hitsOf(hit);
        when(operations.search(any(Query.class), eq(Product.class))).thenReturn(hits);

        assertThat(service.search(request(0, 10, null)).content().get(0).highlights()).isEmpty();
    }

    @Test
    @DisplayName("排序映射：PRICE_ASC / PRICE_DESC / NEWEST 落到查询上，RELEVANCE 不加排序")
    @SuppressWarnings("unchecked")
    void sortMapping() {
        SearchHits<Product> hits = hitsOf();
        when(operations.search(any(Query.class), eq(Product.class))).thenReturn(hits);
        ArgumentCaptor<Query> captor = ArgumentCaptor.forClass(Query.class);

        service.search(request(0, 10, ProductSearchRequest.SortOption.PRICE_ASC));
        service.search(request(0, 10, ProductSearchRequest.SortOption.PRICE_DESC));
        service.search(request(0, 10, ProductSearchRequest.SortOption.NEWEST));
        service.search(request(0, 10, ProductSearchRequest.SortOption.RELEVANCE));
        verify(operations, org.mockito.Mockito.times(4)).search(captor.capture(), eq(Product.class));

        List<Query> queries = captor.getAllValues();
        assertThat(sortOf(queries.get(0))).isEqualTo(Sort.by(Sort.Order.asc("price")));
        assertThat(sortOf(queries.get(1))).isEqualTo(Sort.by(Sort.Order.desc("price")));
        assertThat(sortOf(queries.get(2))).isEqualTo(Sort.by(Sort.Order.desc("createdAt")));
        // RELEVANCE 不显式加排序，交给 ES 按 _score
        assertThat(queries.get(3).getSort()).isNull();
    }

    private static Sort sortOf(Query query) {
        return ((NativeQuery) query).getSort();
    }

    @Test
    @DisplayName("聚合统计：分类计数与均价都从 ES 响应里取出来")
    @SuppressWarnings("unchecked")
    void statsReadsAggregations() throws IOException {
        StringTermsBucket b1 = mock(StringTermsBucket.class);
        co.elastic.clients.elasticsearch._types.FieldValue key1 =
                mock(co.elastic.clients.elasticsearch._types.FieldValue.class);
        when(key1.stringValue()).thenReturn("phone");
        when(b1.key()).thenReturn(key1);
        when(b1.docCount()).thenReturn(7L);

        StringTermsBucket b2 = mock(StringTermsBucket.class);
        co.elastic.clients.elasticsearch._types.FieldValue key2 =
                mock(co.elastic.clients.elasticsearch._types.FieldValue.class);
        when(key2.stringValue()).thenReturn("book");
        when(b2.key()).thenReturn(key2);
        when(b2.docCount()).thenReturn(3L);

        @SuppressWarnings("unchecked")
        Buckets<StringTermsBucket> buckets = mock(Buckets.class);
        when(buckets.array()).thenReturn(List.of(b1, b2));
        StringTermsAggregate terms = mock(StringTermsAggregate.class);
        when(terms.buckets()).thenReturn(buckets);

        AvgAggregate avg = mock(AvgAggregate.class);
        when(avg.value()).thenReturn(1599.5);

        Aggregate termsAgg = mock(Aggregate.class);
        when(termsAgg.isSterms()).thenReturn(true);
        when(termsAgg.sterms()).thenReturn(terms);
        Aggregate avgAgg = mock(Aggregate.class);
        when(avgAgg.isAvg()).thenReturn(true);
        when(avgAgg.avg()).thenReturn(avg);

        SearchResponse<Product> response = mock(SearchResponse.class);
        when(response.aggregations()).thenReturn(Map.of("byCategory", termsAgg, "avgPrice", avgAgg));
        when(client.search(any(Function.class), eq(Product.class))).thenReturn(response);

        ProductSearchService.CategoryStats stats = service.stats();

        assertThat(stats.byCategory()).containsExactly(
                Map.entry("phone", 7L), Map.entry("book", 3L));
        assertThat(stats.averagePrice()).isEqualTo(1599.5);
    }

    @Test
    @DisplayName("聚合查询 IO 失败包成 ProductSearchException，不把 IOException 漏到接口层")
    @SuppressWarnings("unchecked")
    void statsWrapsIoFailure() throws IOException {
        when(client.search(any(Function.class), eq(Product.class))).thenThrow(new IOException("boom"));

        assertThatThrownBy(() -> service.stats())
                .isInstanceOf(ProductSearchException.class)
                .hasMessageContaining("聚合统计失败");
    }

    @Test
    @DisplayName("空索引时 avg 桶返回 NaN，对外归一成 0 而不是把 NaN 序列化成 null")
    @SuppressWarnings("unchecked")
    void statsNormalizesNaNForEmptyIndex() throws IOException {
        StringTermsAggregate terms = mock(StringTermsAggregate.class);
        @SuppressWarnings("unchecked")
        Buckets<StringTermsBucket> empty = mock(Buckets.class);
        when(empty.array()).thenReturn(List.of());
        when(terms.buckets()).thenReturn(empty);

        AvgAggregate avg = mock(AvgAggregate.class);
        when(avg.value()).thenReturn(Double.NaN);

        Aggregate termsAgg = mock(Aggregate.class);
        when(termsAgg.isSterms()).thenReturn(true);
        when(termsAgg.sterms()).thenReturn(terms);
        Aggregate avgAgg = mock(Aggregate.class);
        when(avgAgg.isAvg()).thenReturn(true);
        when(avgAgg.avg()).thenReturn(avg);

        SearchResponse<Product> response = mock(SearchResponse.class);
        when(response.aggregations()).thenReturn(Map.of("byCategory", termsAgg, "avgPrice", avgAgg));
        when(client.search(any(Function.class), eq(Product.class))).thenReturn(response);

        ProductSearchService.CategoryStats stats = service.stats();

        assertThat(stats.byCategory()).isEmpty();
        assertThat(stats.averagePrice()).isZero();
    }

    @Test
    @DisplayName("空索引时 avg 桶的 value 是 null（不是 NaN），不能拆箱 NPE 变 500")
    @SuppressWarnings("unchecked")
    void statsNormalizesNullAvgForEmptyIndex() throws IOException {
        StringTermsAggregate terms = mock(StringTermsAggregate.class);
        @SuppressWarnings("unchecked")
        Buckets<StringTermsBucket> empty = mock(Buckets.class);
        when(empty.array()).thenReturn(List.of());
        when(terms.buckets()).thenReturn(empty);

        AvgAggregate avg = mock(AvgAggregate.class);
        when(avg.value()).thenReturn(null);

        Aggregate termsAgg = mock(Aggregate.class);
        when(termsAgg.isSterms()).thenReturn(true);
        when(termsAgg.sterms()).thenReturn(terms);
        Aggregate avgAgg = mock(Aggregate.class);
        when(avgAgg.isAvg()).thenReturn(true);
        when(avgAgg.avg()).thenReturn(avg);

        SearchResponse<Product> response = mock(SearchResponse.class);
        when(response.aggregations()).thenReturn(Map.of("byCategory", termsAgg, "avgPrice", avgAgg));
        when(client.search(any(Function.class), eq(Product.class))).thenReturn(response);

        ProductSearchService.CategoryStats stats = service.stats();

        assertThat(stats.byCategory()).isEmpty();
        assertThat(stats.averagePrice()).isZero();
    }

    @Test
    @DisplayName("get 命中时原样返回，不吞掉文档")
    void getReturnsDocument() {
        Product stored = product("p9", "键盘");
        when(operations.get("p9", Product.class)).thenReturn(stored);

        assertThat(service.get("p9").getName()).isEqualTo("键盘");
    }

    @Test
    @DisplayName("关键词走 must（影响得分），分类/标签/价格走 filter（不影响得分、可缓存）")
    @SuppressWarnings("unchecked")
    void querySplitsMustAndFilter() {
        SearchHits<Product> hits = hitsOf();
        when(operations.search(any(Query.class), eq(Product.class))).thenReturn(hits);
        ProductSearchRequest full = new ProductSearchRequest(
                "手机", "phone", List.of("新品", "包邮"), 100.0, 5000.0,
                ProductSearchRequest.SortOption.PRICE_ASC, 0, 10);

        service.search(full);

        ArgumentCaptor<Query> captor = ArgumentCaptor.forClass(Query.class);
        verify(operations).search(captor.capture(), eq(Product.class));
        co.elastic.clients.elasticsearch._types.query_dsl.BoolQuery bool =
                ((NativeQuery) captor.getValue()).getQuery().bool();

        // must 里只有全文检索一条：放错到 filter 里，结果顺序就变成"按 id"而不是"按相关性"
        assertThat(bool.must()).hasSize(1);
        assertThat(bool.must().get(0).multiMatch().fields()).containsExactly("name^3", "description");
        // 三个结构化条件都必须是 filter，且各自一条
        assertThat(bool.filter()).hasSize(3);
        assertThat(bool.filter().get(0).isTerm()).isTrue();
        assertThat(bool.filter().get(1).isTerms()).isTrue();
        assertThat(bool.filter().get(2).isRange()).isTrue();
        assertThat(bool.filter().get(2).range().number().gte()).isEqualTo(100.0);
        assertThat(bool.filter().get(2).range().number().lte()).isEqualTo(5000.0);
    }

    @Test
    @DisplayName("只给上界/只给下界：range 只带一侧，不带 null")
    @SuppressWarnings("unchecked")
    void rangeAcceptsSingleBound() {
        SearchHits<Product> hits = hitsOf();
        when(operations.search(any(Query.class), eq(Product.class))).thenReturn(hits);

        service.search(new ProductSearchRequest(null, null, null, null, 99.0, null, 0, 10));
        service.search(new ProductSearchRequest(null, null, null, 88.0, null, null, 0, 10));

        ArgumentCaptor<Query> captor = ArgumentCaptor.forClass(Query.class);
        verify(operations, org.mockito.Mockito.times(2)).search(captor.capture(), eq(Product.class));

        var upper = ((NativeQuery) captor.getAllValues().get(0)).getQuery().bool()
                .filter().get(0).range().number();
        assertThat(upper.lte()).isEqualTo(99.0);
        assertThat(upper.gte()).isNull();

        var lower = ((NativeQuery) captor.getAllValues().get(1)).getQuery().bool()
                .filter().get(0).range().number();
        assertThat(lower.gte()).isEqualTo(88.0);
        assertThat(lower.lte()).isNull();
    }

    @Test
    @DisplayName("空关键词/空标签空列表：不加多余条件（否则会变成「什么都不匹配」）")
    @SuppressWarnings("unchecked")
    void blankConditionsAreSkipped() {
        SearchHits<Product> hits = hitsOf();
        when(operations.search(any(Query.class), eq(Product.class))).thenReturn(hits);

        service.search(new ProductSearchRequest("  ", "", List.of(), null, null, null, 0, 10));

        ArgumentCaptor<Query> captor = ArgumentCaptor.forClass(Query.class);
        verify(operations).search(captor.capture(), eq(Product.class));
        var bool = ((NativeQuery) captor.getValue()).getQuery().bool();
        assertThat(bool.must()).isEmpty();
        assertThat(bool.filter()).isEmpty();
    }

    @Test
    @DisplayName("聚合请求本身要对：只查 products 索引、size=0、两个聚合都带上")
    @SuppressWarnings("unchecked")
    void statsSendsSizeZeroAndBothAggregations() throws IOException {
        StringTermsAggregate terms = mock(StringTermsAggregate.class);
        @SuppressWarnings("unchecked")
        Buckets<StringTermsBucket> emptyBuckets = mock(Buckets.class);
        when(emptyBuckets.array()).thenReturn(List.of());
        when(terms.buckets()).thenReturn(emptyBuckets);
        Aggregate termsAgg = mock(Aggregate.class);
        when(termsAgg.isSterms()).thenReturn(true);
        when(termsAgg.sterms()).thenReturn(terms);
        Aggregate avgAgg = mock(Aggregate.class);
        when(avgAgg.isAvg()).thenReturn(true);
        when(avgAgg.avg()).thenReturn(mock(AvgAggregate.class));
        SearchResponse<Product> response = mock(SearchResponse.class);
        when(response.aggregations()).thenReturn(Map.of("byCategory", termsAgg, "avgPrice", avgAgg));
        // ES 客户端是"传进去一个构造器、由它自己调用"，mock 不调用的话请求体根本没被构建过
        when(client.search(any(Function.class), eq(Product.class))).thenAnswer(invocation -> {
            Function<co.elastic.clients.elasticsearch.core.SearchRequest.Builder,
                    co.elastic.clients.util.ObjectBuilder<co.elastic.clients.elasticsearch.core.SearchRequest>> fn =
                    invocation.getArgument(0);
            co.elastic.clients.elasticsearch.core.SearchRequest request =
                    fn.apply(new co.elastic.clients.elasticsearch.core.SearchRequest.Builder()).build();
            assertThat(request.index()).containsExactly(Product.INDEX_NAME);
            assertThat(request.size()).isZero();
            assertThat(request.aggregations()).containsOnlyKeys("byCategory", "avgPrice");
            return response;
        });

        service.stats();

        verify(client).search(any(Function.class), eq(Product.class));
    }
}
