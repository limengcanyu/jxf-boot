package org.asura.mongodb.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;
import org.asura.mongodb.domain.Product;
import org.asura.mongodb.exception.InsufficientStockException;
import org.asura.mongodb.exception.ProductNotFoundException;
import org.asura.mongodb.service.InventoryService;
import org.asura.mongodb.service.ProductService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.domain.PageImpl;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 商品接口的路由与参数传递。
 *
 * <p>用 {@code @WebMvcTest} 而不是 standalone：搜索接口返回 {@code Page<Product>}，
 * 序列化它依赖 Spring Data 的 Jackson 模块，standalone 里没有这个模块，会直接 500。
 * 这一步顺带证明了"分页结构能被正确序列化成 content/pageable"。
 */
@WebMvcTest(ProductController.class)
class ProductControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ProductService productService;

    @MockitoBean
    private InventoryService inventoryService;

    private static Product sample() {
        Product p = new Product("机械键盘", "外设", new BigDecimal("599.00"), 10, List.of("hot"));
        p.setId("p-1");
        return p;
    }

    @Test
    @DisplayName("POST 创建：请求体映射成 Product，返回 201 与带 id 的文档")
    void createMapsJsonBody() throws Exception {
        when(productService.create(any(Product.class))).thenReturn(sample());

        mockMvc.perform(post("/mongo/products")
                        .contentType("application/json")
                        .content("{\"name\":\"机械键盘\",\"category\":\"外设\",\"price\":599.00,"
                                + "\"stock\":10,\"tags\":[\"hot\"]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value("p-1"))
                .andExpect(jsonPath("$.price").value(599.00));

        ArgumentCaptor<Product> captor = ArgumentCaptor.forClass(Product.class);
        verify(productService).create(captor.capture());
        assertThat(captor.getValue().getName()).isEqualTo("机械键盘");
        assertThat(captor.getValue().getPrice()).isEqualByComparingTo("599.00");
        assertThat(captor.getValue().getTags()).containsExactly("hot");
    }

    @Test
    @DisplayName("POST 创建：请求体里的 id / version / createdAt 进不了实体（只认白名单五字段）")
    void createIgnoresServerFields() throws Exception {
        when(productService.create(any(Product.class))).thenReturn(sample());

        mockMvc.perform(post("/mongo/products")
                        .contentType("application/json")
                        .content("{\"id\":\"forged-id\",\"version\":9,\"createdAt\":\"1999-01-01T00:00:00Z\","
                                + "\"name\":\"机械键盘\",\"price\":599.00,\"stock\":10}"))
                .andExpect(status().isCreated());

        ArgumentCaptor<Product> captor = ArgumentCaptor.forClass(Product.class);
        verify(productService).create(captor.capture());
        assertThat(captor.getValue().getId()).isNull();
        assertThat(captor.getValue().getVersion()).isNull();
        assertThat(captor.getValue().getCreatedAt()).isAfter(java.time.Instant.parse("2020-01-01T00:00:00Z"));
    }

    @Test
    @DisplayName("POST 创建：名称两侧空格在 DTO 里就被 trim，服务层拿到的已是干净值")
    void createTrimsName() throws Exception {
        when(productService.create(any(Product.class))).thenReturn(sample());

        mockMvc.perform(post("/mongo/products")
                        .contentType("application/json")
                        .content("{\"name\":\"  机械键盘  \",\"price\":599.00,\"stock\":10}"))
                .andExpect(status().isCreated());

        ArgumentCaptor<Product> captor = ArgumentCaptor.forClass(Product.class);
        verify(productService).create(captor.capture());
        assertThat(captor.getValue().getName()).isEqualTo("机械键盘");
    }

    @Test
    @DisplayName("POST 创建：缺名称 / 价格非正 / 负库存在入口就 400，不落库")
    void createRejectsInvalidFields() throws Exception {
        for (String body : List.of(
                "{\"price\":1.00,\"stock\":1}",
                "{\"name\":\"   \",\"price\":1.00,\"stock\":1}",
                "{\"name\":\"键盘\",\"price\":0,\"stock\":1}",
                "{\"name\":\"键盘\",\"price\":1.00,\"stock\":-1}")) {
            mockMvc.perform(post("/mongo/products").contentType("application/json").content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.title").value("参数校验失败"))
                    .andExpect(jsonPath("$.errors").isNotEmpty());
        }
        verify(productService, never()).create(any(Product.class));
    }

    @Test
    @DisplayName("GET 单个：id 走 path 变量")
    void getById() throws Exception {
        when(productService.get("p-1")).thenReturn(sample());

        mockMvc.perform(get("/mongo/products/p-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("机械键盘"));
    }

    @Test
    @DisplayName("GET 列表：缺省 page=0、size=10，Page 结构能序列化")
    void searchDefaults() throws Exception {
        when(productService.search(any(), any(), eq(0), eq(10)))
                .thenReturn(new PageImpl<>(List.of(sample())));

        mockMvc.perform(get("/mongo/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value("p-1"));
    }

    @Test
    @DisplayName("GET 列表：minPrice 按 BigDecimal 解析（不做 double 截断）")
    void searchBindsDecimalParam() throws Exception {
        when(productService.search(eq("外设"), eq(new BigDecimal("0.10")), eq(2), eq(5)))
                .thenReturn(new PageImpl<>(List.of()));

        mockMvc.perform(get("/mongo/products")
                        .param("category", "外设")
                        .param("minPrice", "0.10")
                        .param("page", "2")
                        .param("size", "5"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("GET 列表：minPrice 不是数字 → 400")
    void searchRejectsBadDecimal() throws Exception {
        mockMvc.perform(get("/mongo/products").param("minPrice", "abc"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("GET 按标签：标签进 path")
    void byTag() throws Exception {
        when(productService.findByTag("hot")).thenReturn(List.of(sample()));

        mockMvc.perform(get("/mongo/products/tags/hot"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("p-1"));
    }

    @Test
    @DisplayName("GET 统计：分类聚合直接序列化")
    void stats() throws Exception {
        when(productService.statsByCategory()).thenReturn(
                List.of(new ProductService.CategoryStats("外设", 2, 15, new BigDecimal("599.50"))));

        mockMvc.perform(get("/mongo/products/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].category").value("外设"))
                .andExpect(jsonPath("$[0].totalStock").value(15))
                .andExpect(jsonPath("$[0].avgPrice").value(599.50));
    }

    @Test
    @DisplayName("POST 转移：三个参数都必填，成功返回 success=true")
    void transfer() throws Exception {
        mockMvc.perform(post("/mongo/products/transfer")
                        .param("fromId", "a").param("toId", "b").param("quantity", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.quantity").value(3));

        verify(inventoryService).transfer("a", "b", 3);
    }

    @Test
    @DisplayName("POST 转移：缺 toId 时 400，不会调用 service")
    void transferRequiresParams() throws Exception {
        mockMvc.perform(post("/mongo/products/transfer")
                        .param("fromId", "a").param("quantity", "3"))
                .andExpect(status().isBadRequest());

        verify(inventoryService, never()).transfer(any(), any(), any(Integer.class));
    }

    @Test
    @DisplayName("库存不足回 409 Conflict（整改前是 500 系统内部错误）")
    void insufficientStockReturns409() throws Exception {
        doThrow(new InsufficientStockException("a", 1, 3)).when(inventoryService).transfer("a", "b", 3);

        mockMvc.perform(post("/mongo/products/transfer")
                        .param("fromId", "a").param("toId", "b").param("quantity", "3"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("库存不足"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("可用 1，需要 3")));
    }

    @Test
    @DisplayName("源商品不存在回 404、数量非法回 400（整改前都是 500）")
    void transferDistinguishesNotFoundAndBadRequest() throws Exception {
        doThrow(new ProductNotFoundException("a", "源商品")).when(inventoryService).transfer("a", "b", 1);
        mockMvc.perform(post("/mongo/products/transfer")
                        .param("fromId", "a").param("toId", "b").param("quantity", "1"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("源商品不存在: a"));

        doThrow(new IllegalArgumentException("转移数量必须大于 0")).when(inventoryService).transfer("a", "b", 0);
        mockMvc.perform(post("/mongo/products/transfer")
                        .param("fromId", "a").param("toId", "b").param("quantity", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("转移数量必须大于 0"));
    }

}