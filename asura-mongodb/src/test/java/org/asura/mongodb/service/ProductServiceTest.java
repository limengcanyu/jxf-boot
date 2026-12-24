package org.asura.mongodb.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.asura.mongodb.domain.Product;
import org.asura.mongodb.exception.ProductNotFoundException;
import org.asura.mongodb.repository.ProductRepository;
import org.bson.Document;
import org.bson.types.Decimal128;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationResults;

/**
 * 商品服务：分页参数夹取、三级查询分支、聚合结果的三形态转换。
 *
 * <p>这里不用 {@code verify} 断言分页参数，而是用 {@code thenAnswer} 把入参记下来。
 * 原因是 repository 接口上存在多个同名重载，verify 与 stub 很容易落到不同重载上
 * （表现为 "zero interactions" 但实际调用过），捕获入参更可靠。
 */
class ProductServiceTest {

    private final ProductRepository repository = mock(ProductRepository.class);
    private final MongoTemplate mongoTemplate = mock(MongoTemplate.class);
    private final ProductService service = new ProductService(repository, mongoTemplate);

    private final AtomicReference<Pageable> lastPageable = new AtomicReference<>();

    private void stubFindAll(Page<Product> page) {
        when(repository.findAll(any(Pageable.class))).thenAnswer(inv -> {
            lastPageable.set(inv.getArgument(0));
            return page;
        });
    }

    @Test
    @DisplayName("create 会清空入参 id，避免调用方指定 id 覆盖已有文档")
    void createClearsId() {
        Product input = new Product("键盘", "外设", new BigDecimal("599.00"), 10, List.of("hot"));
        input.setId("client-supplied");
        when(repository.save(input)).thenAnswer(inv -> {
            Product p = inv.getArgument(0);
            p.setId("generated");
            return p;
        });

        Product saved = service.create(input);

        assertThat(saved.getId()).isEqualTo("generated");
    }

    @Test
    @DisplayName("create 清掉客户端给的 version：非空版本号会被 save 当成已存在文档，定位不到 id 就抛异常（实测 500）")
    void createClearsVersion() {
        Product input = new Product("键盘", "外设", new BigDecimal("599.00"), 10, List.of());
        input.setVersion(9L);
        when(repository.save(any(Product.class))).thenAnswer(inv -> inv.getArgument(0));

        service.create(input);

        assertThat(input.getVersion()).isNull();
    }

    @Test
    @DisplayName("create 用服务端时间覆盖 createdAt：请求里带的创建时间不可信")
    void createOverwritesCreatedAt() {
        Product input = new Product("键盘", "外设", new BigDecimal("599.00"), 10, List.of());
        input.setCreatedAt(java.time.Instant.parse("1999-01-01T00:00:00Z"));
        when(repository.save(any(Product.class))).thenAnswer(inv -> inv.getArgument(0));

        java.time.Instant before = java.time.Instant.now().minusSeconds(1);
        Product saved = service.create(input);

        assertThat(saved.getCreatedAt()).isAfter(before);
    }

    @Test
    @DisplayName("create 把名称与分类 trim 掉：@Indexed 眼里 \"  键盘  \" 与 \"键盘\" 是两个值")
    void createTrimsNameAndCategory() {
        Product input = new Product("  键盘  ", "  外设  ", new BigDecimal("599.00"), 10, null);
        when(repository.save(any(Product.class))).thenAnswer(inv -> inv.getArgument(0));

        Product saved = service.create(input);

        assertThat(saved.getName()).isEqualTo("键盘");
        assertThat(saved.getCategory()).isEqualTo("外设");
        assertThat(saved.getTags()).isEmpty();
    }

    @Test
    @DisplayName("create 拒绝超长名称与分类，也拒绝整包为空")
    void createRejectsOutOfRange() {
        when(repository.save(any(Product.class))).thenAnswer(inv -> inv.getArgument(0));

        assertThatThrownBy(() -> service.create(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("商品内容不能为空");
        assertThatThrownBy(() -> service.create(
                new Product("z".repeat(201), null, new BigDecimal("1"), 1, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("商品名称不能超过 200 个字符");
        assertThatThrownBy(() -> service.create(
                new Product("键盘", "c".repeat(65), new BigDecimal("1"), 1, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("分类不能超过 64 个字符");
        assertThatThrownBy(() -> service.create(
                new Product("   ", null, new BigDecimal("1"), 1, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("商品名称不能为空");
    }

    @Test
    @DisplayName("create 归一整包标签：null 与空白元素丢掉，避免 null 进数组后聚合报错")
    void createNormalisesTags() {
        Product input = new Product("键盘", null, new BigDecimal("1"), 1,
                java.util.Arrays.asList("  hot  ", null, "  "));
        when(repository.save(any(Product.class))).thenAnswer(inv -> inv.getArgument(0));

        assertThat(service.create(input).getTags()).containsExactly("hot");
    }

    @Test
    @DisplayName("get 命中时原样返回文档")
    void getReturnsProduct() {
        Product product = new Product("鼠标", "外设", new BigDecimal("99.00"), 5, List.of());
        product.setId("p-1");
        when(repository.findById("p-1")).thenReturn(Optional.of(product));

        assertThat(service.get("p-1")).isSameAs(product);
    }

    @Test
    @DisplayName("get 不存在时抛 ProductNotFoundException（带 404 注解）")
    void getMissingThrows() {
        when(repository.findById("missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get("missing"))
                .isInstanceOf(ProductNotFoundException.class)
                .hasMessageContaining("missing");
    }

    @Test
    @DisplayName("search 无条件：走 findAll，价格倒序")
    void searchWithoutFilters() {
        Page<Product> page = new PageImpl<>(List.of());
        stubFindAll(page);

        Page<Product> returned = service.search(null, null, 0, 10);

        assertThat(returned).isSameAs(page);
        assertThat(lastPageable.get().getSort()).isEqualTo(Sort.by(Sort.Direction.DESC, "price"));
    }

    @Test
    @DisplayName("search 只有分类：走 findByCategory")
    void searchByCategoryOnly() {
        Page<Product> page = new PageImpl<>(List.of());
        when(repository.findByCategory(eq("外设"), any(Pageable.class))).thenAnswer(inv -> {
            lastPageable.set(inv.getArgument(1));
            return page;
        });

        assertThat(service.search("外设", null, 0, 10)).isSameAs(page);
        assertThat(lastPageable.get().getSort()).isEqualTo(Sort.by(Sort.Direction.DESC, "price"));
    }

    @Test
    @DisplayName("search 分类 + 最低价：走派生查询")
    void searchByCategoryAndMinPrice() {
        BigDecimal minPrice = new BigDecimal("100");
        Page<Product> page = new PageImpl<>(List.of());
        when(repository.findByCategoryAndPriceGreaterThanEqual(eq("外设"), eq(minPrice), any(Pageable.class)))
                .thenAnswer(inv -> {
                    lastPageable.set(inv.getArgument(2));
                    return page;
                });

        assertThat(service.search("外设", minPrice, 0, 10)).isSameAs(page);
        assertThat(lastPageable.get()).isNotNull();
    }

    @Test
    @DisplayName("空白分类 + 无最低价 = 无条件查询，不查 category=\"\"")
    void blankCategoryFallsBackToAll() {
        Page<Product> page = new PageImpl<>(List.of());
        stubFindAll(page);

        assertThat(service.search("   ", null, 0, 10)).isSameAs(page);
        assertThat(lastPageable.get()).isNotNull();
    }

    @Test
    @DisplayName("只给最低价时也必须真的按价格过滤：分类为空不能把 minPrice 吞掉")
    void searchByMinPriceWithoutCategory() {
        Page<Product> page = new PageImpl<>(List.of());
        AtomicReference<BigDecimal> capturedPrice = new AtomicReference<>();
        when(repository.findByPriceGreaterThanEqual(any(BigDecimal.class), any(Pageable.class)))
                .thenAnswer(inv -> {
                    capturedPrice.set(inv.getArgument(0));
                    return page;
                });

        Page<Product> returned = service.search(null, new BigDecimal("500"), 0, 10);

        assertThat(returned).isSameAs(page);
        assertThat(capturedPrice.get()).isEqualByComparingTo("500");
        // 没有条件分支以后，findAll 一次都不该被调用（否则就是又把过滤丢了）
        org.mockito.Mockito.verify(repository, org.mockito.Mockito.never()).findAll(any(Pageable.class));
    }

    @Test
    @DisplayName("空白分类 + 最低价：同样走价格过滤而不是 findAll")
    void blankCategoryWithMinPriceStillFilters() {
        Page<Product> page = new PageImpl<>(List.of());
        when(repository.findByPriceGreaterThanEqual(any(BigDecimal.class), any(Pageable.class)))
                .thenReturn(page);

        assertThat(service.search("   ", new BigDecimal("1"), 0, 10)).isSameAs(page);
    }

    @Test
    @DisplayName("create 拒绝空价格、非正价格与负库存：负库存会让库存检查永久失效")
    void createValidatesPriceAndStock() {
        Product noPrice = new Product("无价", "外设", null, 1, List.of());
        assertThatThrownBy(() -> service.create(noPrice))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("价格");

        Product zeroPrice = new Product("零元购", "外设", BigDecimal.ZERO, 1, List.of());
        assertThatThrownBy(() -> service.create(zeroPrice))
                .isInstanceOf(IllegalArgumentException.class);

        Product negativeStock = new Product("负库存", "外设", new BigDecimal("1.00"), -5, List.of());
        assertThatThrownBy(() -> service.create(negativeStock))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("库存");

        org.mockito.Mockito.verify(repository, org.mockito.Mockito.never()).save(any(Product.class));
    }

    @Test
    @DisplayName("page 负数夹到 0，size 夹到 1..100")
    void pageAndSizeAreClamped() {
        stubFindAll(new PageImpl<>(List.of()));

        service.search(null, null, -5, 0);
        assertThat(lastPageable.get().getPageNumber()).isZero();
        assertThat(lastPageable.get().getPageSize()).isEqualTo(1);

        service.search(null, null, 3, 5000);
        assertThat(lastPageable.get().getPageNumber()).isEqualTo(3);
        assertThat(lastPageable.get().getPageSize()).isEqualTo(100);
    }

    @Test
    @DisplayName("按标签查询直接透传")
    void findByTag() {
        when(repository.findByTagsContaining("hot")).thenReturn(List.of());

        assertThat(service.findByTag("hot")).isEmpty();
    }

    @Test
    @DisplayName("聚合：Decimal128 / Double / null 三种均价都要能转成 BigDecimal")
    void statsHandlesAllAvgPriceShapes() {
        @SuppressWarnings("unchecked")
        AggregationResults<Document> results = mock(AggregationResults.class);
        when(results.getMappedResults()).thenReturn(List.of(
                new Document("_id", "外设").append("productCount", 2).append("totalStock", 15)
                        .append("avgPrice", new Decimal128(new BigDecimal("599.50"))),
                new Document("_id", "家具").append("productCount", 1).append("totalStock", 3)
                        .append("avgPrice", 1899.0d),
                new Document("_id", "赠品").append("productCount", 1).append("totalStock", 0)
                        .append("avgPrice", null),
                // 驱动版本不同时 $avg 可能直接给 BigDecimal，这条分支同样要走通
                new Document("_id", "图书").append("productCount", 1).append("totalStock", 5)
                        .append("avgPrice", new BigDecimal("59.90"))));
        // 集合名必须从实体推导（Product.class），不能是硬编码的 "product"
        when(mongoTemplate.aggregate(any(Aggregation.class), eq(Product.class), eq(Document.class)))
                .thenReturn(results);

        List<ProductService.CategoryStats> stats = service.statsByCategory();

        assertThat(stats).hasSize(4);
        assertThat(stats.get(0).category()).isEqualTo("外设");
        assertThat(stats.get(0).productCount()).isEqualTo(2);
        assertThat(stats.get(0).totalStock()).isEqualTo(15);
        assertThat(stats.get(0).avgPrice()).isEqualByComparingTo("599.50");
        assertThat(stats.get(1).avgPrice()).isEqualByComparingTo("1899.0");
        assertThat(stats.get(2).avgPrice()).isEqualByComparingTo("0");
        assertThat(stats.get(3).avgPrice()).isEqualByComparingTo("59.90");
    }

    @Test
    @DisplayName("create 把客户端给的 id 置空后交给 Mongo：只断言返回值时，把 setId(null) 删掉照样绿")
    void createBlankIdBeforeSave() {
        Product input = new Product("键盘", "外设", new BigDecimal("599.00"), 10, List.of());
        input.setId("client-supplied");
        when(repository.save(any(Product.class))).thenAnswer(inv -> inv.getArgument(0));

        service.create(input);

        assertThat(input.getId()).isNull();
    }

    @Test
    @DisplayName("长度与库存的边界是「上限+1 才拒」：名称 200、分类 64 合法，库存 0 合法")
    void createAcceptsBoundaryValues() {
        when(repository.save(any(Product.class))).thenAnswer(inv -> inv.getArgument(0));

        Product atLimits = new Product("z".repeat(200), "c".repeat(64), new BigDecimal("1.00"), 0, List.of());
        assertThat(service.create(atLimits)).isNotNull();

        assertThatThrownBy(() -> service.create(
                new Product("z".repeat(201), "外设", new BigDecimal("1.00"), 1, List.of())))
                .hasMessageContaining("名称");
        assertThatThrownBy(() -> service.create(
                new Product("键盘", "c".repeat(65), new BigDecimal("1.00"), 1, List.of())))
                .hasMessageContaining("分类");
        assertThatThrownBy(() -> service.create(
                new Product("键盘", "外设", new BigDecimal("1.00"), -1, List.of())))
                .hasMessageContaining("库存");
    }

    @Test
    @DisplayName("findByTag 必须把仓储返回的结果原样带回：写成 return emptyList 会让按标签搜索永远是空页")
    void findByTagReturnsRepositoryResult() {
        List<Product> found = List.of(
                new Product("键盘", "外设", new BigDecimal("599.00"), 10, List.of("hot")));
        when(repository.findByTagsContaining("hot")).thenReturn(found);

        assertThat(service.findByTag("hot")).isSameAs(found);
    }

    @Test
    @DisplayName("create 拒绝空名称：name 是 @Indexed 字段，落 null 会得到搜不到的脏文档")
    void createRejectsBlankName() {
        Product noName = new Product(null, "外设", new BigDecimal("1.00"), 1, List.of());
        assertThatThrownBy(() -> service.create(noName))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("名称");

        Product blankName = new Product("   ", "外设", new BigDecimal("1.00"), 1, List.of());
        assertThatThrownBy(() -> service.create(blankName))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("名称");

        org.mockito.Mockito.verify(repository, org.mockito.Mockito.never()).save(any(Product.class));
    }
}
