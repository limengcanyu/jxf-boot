package org.asura.elasticsearch.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.asura.elasticsearch.domain.Product;
import org.asura.elasticsearch.repository.ProductRepository;
import org.asura.elasticsearch.exception.ProductNotFoundException;
import org.asura.elasticsearch.web.dto.ProductHit;
import org.asura.elasticsearch.web.dto.ProductSearchRequest;
import org.asura.elasticsearch.web.dto.SearchPage;
import org.asura.test.container.AbstractElasticsearchIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import co.elastic.clients.json.JsonpMapper;
import co.elastic.clients.json.jackson.Jackson3JsonpMapper;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.core.IndexOperations;

@SpringBootTest
class ProductSearchIT extends AbstractElasticsearchIntegrationTest {

    @Autowired
    private ProductSearchService service;

    @Autowired
    private ProductRepository repository;

    @Autowired
    private ElasticsearchOperations operations;

    @Autowired
    private JsonpMapper jsonpMapper;

    @Test
    @DisplayName("ES 客户端用的是 Jackson 3 的 mapper，不是 Boot 默认的 Jackson 2")
    void clientUsesJackson3Mapper() {
        // 这条是唯一能证明 ElasticsearchJsonMapperConfig 真的生效的地方：Boot 默认会装配
        // JacksonJsonpMapper，功能上照样能读写（所以别的用例不会红），只有断言类型才看得出来。
        assertThat(jsonpMapper).isInstanceOf(Jackson3JsonpMapper.class);
    }

    @BeforeEach
    void reseedIndex() {
        // 每个用例从空索引开始：ES 没有事务，只能靠“重建索引 + 重灌数据”保证互不干扰
        IndexOperations indexOps = operations.indexOps(Product.class);
        if (indexOps.exists()) {
            indexOps.delete();
        }
        indexOps.createWithMapping();

        Instant now = Instant.now();
        service.indexAll(List.of(
                product("p1", "机械键盘", "87 键有线机械键盘，青轴", "外设", List.of("键盘", "有线"), 599, 10, now.minus(Duration.ofDays(2))),
                product("p2", "人体工学椅", "网面透气，可调节腰托", "家具", List.of("椅子"), 1899, 5, now.minus(Duration.ofDays(1))),
                product("p3", "机械键盘腕托", "记忆棉腕托", "外设", List.of("键盘"), 99, 30, now),
                product("p4", "无线鼠标", "静音按键，续航 12 个月", "外设", List.of("鼠标"), 299, 20, now.minus(Duration.ofDays(3))),
                product("p5", "显示器支架", "气弹簧单臂支架", "家具", List.of("支架"), 399, 8, now.minus(Duration.ofHours(4)))));
        // 近实时：不刷新的话下面立刻查可能是空的
        service.refresh();
    }

    @Test
    @DisplayName("写入后能按 id 读回，字段类型与时间都被正确映射")
    void shouldIndexAndReadBack() {
        Product product = service.get("p1");

        assertThat(product.getName()).isEqualTo("机械键盘");
        assertThat(product.getCategory()).isEqualTo("外设");
        assertThat(product.getPrice()).isEqualTo(599);
        assertThat(product.getTags()).containsExactly("键盘", "有线");
        assertThat(product.getCreatedAt()).isNotNull();
        assertThat(repository.count()).isEqualTo(5);
    }

    @Test
    @DisplayName("关键词搜索按 name 优先命中，并返回高亮片段")
    void shouldSearchKeywordWithHighlight() {
        SearchPage<ProductHit> page = service.search(
                new ProductSearchRequest("机械键盘", null, null, null, null, null, 0, 10));

        assertThat(page.total()).isGreaterThanOrEqualTo(1);
        assertThat(page.content()).extracting(hit -> hit.product().id()).contains("p1");
        ProductHit top = page.content().getFirst();
        assertThat(top.highlights()).isNotEmpty();
        assertThat(String.join(" ", top.highlights())).contains("<em>");
        assertThat(top.score()).isGreaterThan(0f);
    }

    @Test
    @DisplayName("分类 + 价格区间过滤：filter 不影响得分，但结果必须精确")
    void shouldFilterByCategoryAndPrice() {
        SearchPage<ProductHit> page = service.search(
                new ProductSearchRequest(null, "外设", null, 200.0, 600.0, null, 0, 10));

        Set<String> ids = page.content().stream().map(hit -> hit.product().id()).collect(Collectors.toSet());
        assertThat(ids).containsExactlyInAnyOrder("p1", "p4");
        assertThat(page.total()).isEqualTo(2);
    }

    @Test
    @DisplayName("标签用 terms 过滤：数组字段里任一命中即可")
    void shouldFilterByTags() {
        SearchPage<ProductHit> page = service.search(
                new ProductSearchRequest(null, null, List.of("键盘"), null, null, null, 0, 10));

        assertThat(page.content()).extracting(hit -> hit.product().id())
                .containsExactlyInAnyOrder("p1", "p3");
    }

    @Test
    @DisplayName("按价格倒序分页：总数准确，跨页不重复")
    void shouldPageAndSortByPrice() {
        SearchPage<ProductHit> first = service.search(
                new ProductSearchRequest(null, null, null, null, null,
                        ProductSearchRequest.SortOption.PRICE_DESC, 0, 2));
        assertThat(first.total()).isEqualTo(5);
        assertThat(first.content()).extracting(hit -> hit.product().price())
                .containsExactly(1899.0, 599.0);

        SearchPage<ProductHit> second = service.search(
                new ProductSearchRequest(null, null, null, null, null,
                        ProductSearchRequest.SortOption.PRICE_DESC, 1, 2));
        assertThat(second.content()).extracting(hit -> hit.product().price())
                .containsExactly(399.0, 299.0);
    }

    @Test
    @DisplayName("聚合：分类计数与均价都来自同一次查询")
    void shouldAggregateByCategory() {
        ProductSearchService.CategoryStats stats = service.stats();

        assertThat(stats.byCategory()).containsEntry("外设", 3L).containsEntry("家具", 2L);
        assertThat(stats.averagePrice()).isEqualTo((599 + 1899 + 99 + 299 + 399) / 5.0, org.assertj.core.data.Offset.offset(0.001));
    }

    @Test
    @DisplayName("查不到抛 ProductNotFoundException；删除后立即查不到")
    void shouldThrowWhenProductMissing() {
        assertThatThrownBy(() -> service.get("not-exists"))
                .isInstanceOf(ProductNotFoundException.class)
                .hasMessageContaining("not-exists");

        service.delete("p1");
        service.refresh();
        assertThatThrownBy(() -> service.get("p1")).isInstanceOf(ProductNotFoundException.class);
    }

    @Test
    @DisplayName("区间参数传反了直接拒绝，不发无意义的查询")
    void shouldRejectInvertedPriceRange() {
        assertThatThrownBy(() -> service.search(
                new ProductSearchRequest(null, null, null, 600.0, 100.0, null, 0, 10)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("minPrice");
    }

    @Test
    @DisplayName("声明式仓库的派生方法与 @Query 真能跑：接口里写着不等于 ES 认")
    void repositoryMethodsActuallyWork() {
        // 派生查询：字段等值 + 分页
        assertThat(repository.findByCategory("外设", org.springframework.data.domain.PageRequest.of(0, 10))
                .getTotalElements()).isEqualTo(3);

        // 派生查询：区间（p3 是 99，正好落在下界外面，别把"含端点"写错）
        assertThat(repository.findByPriceBetween(100, 400))
                .extracting(Product::getId)
                .containsExactlyInAnyOrder("p4", "p5");
        assertThat(repository.findByPriceBetween(99, 99))
                .extracting(Product::getId)
                .as("区间是闭区间：99 必须能命中")
                .containsExactly("p3");

        // 原生 DSL（@Query）：别名字段写错只有真跑才会暴露
        assertThat(repository.searchInCategory("键盘", "外设"))
                .extracting(Product::getId)
                .contains("p1", "p3");
    }

    @Test
    @DisplayName("name.keyword 子字段真的存在：按它排序不会报 No mapping found")
    void nameKeywordSubfieldIsSortable() {
        NativeQuery query = NativeQuery.builder()
                .withQuery(co.elastic.clients.elasticsearch._types.query_dsl.Query.of(
                        q -> q.matchAll(m -> m)))
                .withSort(org.springframework.data.domain.Sort.by("name.keyword"))
                .withPageable(org.springframework.data.domain.PageRequest.of(0, 10))
                .build();

        var hits = operations.search(query, Product.class);

        // 排序值里会出现 name.keyword：字段不存在时 ES 会直接抛异常，走不到这里
        assertThat(hits.getSearchHits()).hasSize(5);
        assertThat(hits.getSearchHits().get(0).getSortValues()).isNotEmpty();
    }

    @Test
    @DisplayName("深翻页在服务层就被拒（400），不会变成 ES 的 result window 500")
    void deepPagingIsRejectedBeforeHittingEs() {
        assertThatThrownBy(() -> service.search(new ProductSearchRequest(
                null, null, null, null, null, null, 101, 100)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("10000");
    }

    private Product product(String id, String name, String description, String category,
                            List<String> tags, double price, int stock, Instant createdAt) {
        return Product.builder()
                .id(id)
                .name(name)
                .description(description)
                .category(category)
                .tags(tags)
                .price(price)
                .stock(stock)
                .createdAt(createdAt)
                .build();
    }
}