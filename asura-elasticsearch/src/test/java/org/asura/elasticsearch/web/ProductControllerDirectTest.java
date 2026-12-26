package org.asura.elasticsearch.web;

import org.asura.elasticsearch.domain.Product;
import org.asura.elasticsearch.service.ProductSearchService;
import org.asura.elasticsearch.web.dto.IndexProductRequest;
import org.asura.elasticsearch.web.dto.ProductHit;
import org.asura.elasticsearch.web.dto.ProductSearchRequest;
import org.asura.elasticsearch.web.dto.ProductView;
import org.asura.elasticsearch.web.dto.SearchPage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 直接调 Controller 方法本体。
 *
 * <p>为什么不能只靠 {@code ProductControllerTest}：那是个 {@code @WebMvcTest} 切片，
 * 在 PIT 的 minion 里不构成判据——`request.tags() == null ? List.of() : request.tags()`
 * 被取反之后，切片测试照样绿，变异就存活了。这里 {@code new} 出 Controller、把 service 换成 mock，
 * 一步一步盯参数与返回值。</p>
 */
@DisplayName("ProductController 方法本体：参数怎么落、返回值怎么透传")
class ProductControllerDirectTest {

    private final ProductSearchService service = mock(ProductSearchService.class);

    private final ProductController controller = new ProductController(service);

    @Test
    @DisplayName("建索引不带 tags：落成空列表，不把 null 交给服务层")
    void indexWithoutTagsUsesEmptyList() {
        when(service.index(any(Product.class))).thenAnswer(invocation -> invocation.getArgument(0));

        controller.index(new IndexProductRequest("手机", "一款手机", "数码", null, 399.0, 12));

        Product saved = captureIndexed();
        assertThat(saved.getTags()).isEmpty();
        assertThat(saved.getName()).isEqualTo("手机");
        assertThat(saved.getDescription()).isEqualTo("一款手机");
        assertThat(saved.getCategory()).isEqualTo("数码");
        assertThat(saved.getPrice()).isEqualTo(399.0);
        assertThat(saved.getStock()).isEqualTo(12);
        // id 与 createdAt 由服务端生成：调用方传什么都盖掉
        assertThat(saved.getId()).isNotNull();
        assertThat(UUID.fromString(saved.getId()).toString()).isEqualTo(saved.getId());
        assertThat(saved.getCreatedAt()).isNotNull().isBefore(Instant.now().plusSeconds(1));
    }

    @Test
    @DisplayName("建索引带 tags：原样透传，顺序不变")
    void indexWithTagsKeepsThem() {
        when(service.index(any(Product.class))).thenAnswer(invocation -> invocation.getArgument(0));

        controller.index(new IndexProductRequest("手机", "一款手机", "数码", List.of("新品", "热卖"), 399.0, 12));

        assertThat(captureIndexed().getTags()).containsExactly("新品", "热卖");
    }

    @Test
    @DisplayName("其余四个方法都是纯透传：返回值/参数一个字不改")
    void otherEndpointsArePassThrough() {
        Product product = Product.builder().id("p1").name("手机").tags(List.of()).price(1.0).stock(1)
                .createdAt(Instant.EPOCH).build();
        when(service.get("p1")).thenReturn(product);
        SearchPage<ProductHit> page = new SearchPage<ProductHit>(List.of(), 0, 0, 10);
        ProductSearchRequest request = new ProductSearchRequest(null, null, null, null, null, null, 0, 10);
        when(service.search(request)).thenReturn(page);
        when(service.stats()).thenReturn(new ProductSearchService.CategoryStats(Map.of("数码", 3L), 12.5));

        assertThat(controller.get("p1").id()).isEqualTo("p1");
        assertThat(controller.search(request)).isSameAs(page);
        assertThat(controller.stats().averagePrice()).isEqualTo(12.5);

        controller.delete("p1");
        controller.refresh();
        verify(service).delete("p1");
        verify(service).refresh();
    }

    private Product captureIndexed() {
        ArgumentCaptor<Product> captor = ArgumentCaptor.forClass(Product.class);
        verify(service).index(captor.capture());
        return captor.getValue();
    }
}