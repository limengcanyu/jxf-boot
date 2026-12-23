package org.asura.elasticsearch.web;

import org.asura.elasticsearch.domain.Product;
import org.asura.elasticsearch.exception.ProductNotFoundException;
import org.asura.elasticsearch.exception.ProductSearchException;
import org.asura.elasticsearch.service.ProductSearchService;
import org.asura.elasticsearch.web.dto.ProductHit;
import org.asura.elasticsearch.web.dto.ProductSearchRequest;
import org.asura.elasticsearch.web.dto.ProductView;
import org.asura.elasticsearch.web.dto.SearchPage;
import org.asura.elasticsearch.web.exception.ApiExceptionHandler;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import org.mockito.ArgumentCaptor;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 商品接口的 Web 层切片。
 *
 * <p>重点在两件事：建索引时 id 由服务端生成（调用方传 id 直接 400，而不是悄悄丢掉），
 * 以及三类失败各自的 HTTP 语义——找不到 404、条件自相矛盾 400、ES 挂了 503。</p>
 */
@WebMvcTest(ProductController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import(ApiExceptionHandler.class)
class ProductControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ProductSearchService productSearchService;

    private static Product product(String id) {
        Product p = new Product();
        p.setId(id);
        p.setName("机械键盘");
        p.setDescription("87 键");
        p.setCategory("keyboard");
        p.setTags(List.of("办公"));
        p.setPrice(399.0);
        p.setStock(12);
        p.setCreatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        return p;
    }

    @Test
    @DisplayName("建索引：请求体里带 id 这类服务端字段 → 400 点名，不落库")
    void indexRejectsClientChosenId() throws Exception {
        mvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"id":"client-chosen","name":"机械键盘","category":"keyboard",
                                 "tags":["办公"],"price":399.0,"stock":12}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("请求体无法解析"))
                .andExpect(jsonPath("$.detail").value("请求体包含未知字段：id，请检查字段拼写"))
                .andExpect(jsonPath("$.field").value("id"));

        verify(productSearchService, never()).index(any(Product.class));
    }

    @Test
    void indexGeneratesIdAndReturnsCreated() throws Exception {
        when(productSearchService.index(any(Product.class))).thenAnswer(inv -> inv.getArgument(0));

        mvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"机械键盘","category":"keyboard",
                                 "tags":["办公"],"price":399.0,"stock":12}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.name").value("机械键盘"))
                .andExpect(jsonPath("$.price").value(399.0));
    }

    @Test
    @DisplayName("建索引请求不带 tags 时落成空列表，而不是把 null 存进 ES")
    void indexWithoutTagsUsesEmptyList() throws Exception {
        when(productSearchService.index(any(Product.class))).thenAnswer(inv -> inv.getArgument(0));

        mvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"机械键盘\",\"category\":\"keyboard\",\"price\":399.0,\"stock\":12}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tags").isEmpty());
    }

    @Test
    void indexWithoutNameIsRejected() throws Exception {
        mvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"category\":\"keyboard\",\"price\":1.0,\"stock\":1}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void indexWithNegativePriceIsRejected() throws Exception {
        mvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"键盘\",\"category\":\"keyboard\",\"price\":-1.0,\"stock\":1}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("漏传 price：400 且点名 price，不是「JSON parse error: Cannot map null into type double」")
    void indexWithoutPriceNamesTheField() throws Exception {
        mvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"键盘\",\"category\":\"keyboard\",\"stock\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("参数校验失败"))
                .andExpect(jsonPath("$.errors.price").value("价格不能为空"));
    }

    @Test
    @DisplayName("price 传字符串：400 且透出 Jackson 的原话，不是一句通用兜底")
    void indexWithStringPriceReportsJacksonReason() throws Exception {
        mvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"键盘\",\"category\":\"keyboard\",\"price\":\"abc\",\"stock\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("请求体无法解析"))
                // Jackson 原话点名收到的值（abc）与期望的类型；通用兜底文案里两者都没有
                // 同时钉住"只留第一句"：原话后面那段 " at [Source: ...]" 不该外泄
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.allOf(
                        org.hamcrest.Matchers.containsString("abc"),
                        org.hamcrest.Matchers.containsString("Double"),
                        org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("at [Source")))));

        verify(productSearchService, never()).index(any(Product.class));
    }

    @Test
    @DisplayName("sort 小写也认（price_asc），和 sortDir 的大小写不敏感保持一致")
    void sortIsCaseInsensitive() throws Exception {
        when(productSearchService.search(any())).thenReturn(new SearchPage<>(List.of(), 0, 0, 10));

        mvc.perform(post("/api/products/search")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sort\":\"price_asc\"}"))
                .andExpect(status().isOk());

        ArgumentCaptor<ProductSearchRequest> captor = ArgumentCaptor.forClass(ProductSearchRequest.class);
        verify(productSearchService).search(captor.capture());
        org.assertj.core.api.Assertions.assertThat(captor.getValue().sort())
                .isEqualTo(ProductSearchRequest.SortOption.PRICE_ASC);
    }

    @Test
    @DisplayName("sort 拼错：400 且列出可选值，而不是「not one of the values」")
    void unknownSortListsOptions() throws Exception {
        mvc.perform(post("/api/products/search")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sort\":\"cheap\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("请求体无法解析"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("PRICE_ASC")));
    }

    @Test
    void searchPassesRequestThrough() throws Exception {
        ProductHit hit = new ProductHit(ProductView.of(product("p1")), List.of("<em>键盘</em>"), 1.2f);
        when(productSearchService.search(any())).thenReturn(new SearchPage<>(List.of(hit), 1, 0, 10));

        mvc.perform(post("/api/products/search")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"keyword\":\"键盘\",\"page\":0,\"size\":10}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.content[0].product.name").value("机械键盘"))
                .andExpect(jsonPath("$.content[0].highlights[0]").value("<em>键盘</em>"));
    }

    @Test
    void searchSizeAboveHundredIsRejected() throws Exception {
        mvc.perform(post("/api/products/search")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"keyword\":\"键盘\",\"size\":500}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void getReturnsView() throws Exception {
        when(productSearchService.get("p1")).thenReturn(product("p1"));

        mvc.perform(get("/api/products/p1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("p1"))
                .andExpect(jsonPath("$.tags[0]").value("办公"));
    }

    @Test
    void getMissingBecomes404Problem() throws Exception {
        when(productSearchService.get("nope")).thenThrow(new ProductNotFoundException("nope"));

        mvc.perform(get("/api/products/nope"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("商品不存在"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("nope")));
    }

    @Test
    void invertedPriceRangeBecomes400Problem() throws Exception {
        when(productSearchService.search(any()))
                .thenThrow(new IllegalArgumentException("minPrice 不能大于 maxPrice"));

        mvc.perform(post("/api/products/search")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"minPrice\":100,\"maxPrice\":10}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("搜索条件非法"));
    }

    @Test
    void searchFailureBecomes503WithoutLeakingDetail() throws Exception {
        when(productSearchService.search(any()))
                .thenThrow(new ProductSearchException("聚合统计失败", new java.io.IOException("cluster-7 down")));

        mvc.perform(post("/api/products/search")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.title").value("搜索失败"))
                // 集群地址之类的内部信息不能透给调用方
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("cluster-7"))));
    }

    @Test
    void deleteReturnsNoContent() throws Exception {
        mvc.perform(delete("/api/products/p1"))
                .andExpect(status().isNoContent());

        verify(productSearchService).delete("p1");
    }

    @Test
    void statsReturnsCategoryAndAverage() throws Exception {
        when(productSearchService.stats())
                .thenReturn(new ProductSearchService.CategoryStats(Map.of("keyboard", 2L), 399.0));

        mvc.perform(get("/api/products/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.byCategory.keyboard").value(2))
                .andExpect(jsonPath("$.averagePrice").value(399.0));
    }

    @Test
    void refreshReturnsNoContent() throws Exception {
        mvc.perform(post("/api/products/refresh"))
                .andExpect(status().isNoContent());

        verify(productSearchService).refresh();
    }
}