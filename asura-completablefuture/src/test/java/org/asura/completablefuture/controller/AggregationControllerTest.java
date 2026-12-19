package org.asura.completablefuture.controller;

import org.asura.completablefuture.dto.ProductDetail;
import org.asura.completablefuture.service.AsyncOrchestrator;
import org.asura.completablefuture.service.DemoRemoteService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 聚合接口的单元测试：不启 Spring，直接构造 controller。
 *
 * <p>三个下游固定 80ms / 100ms / 60ms（合计 240ms），因此"并行是否真的生效"可以被
 * {@code costMillis} 钉住——串行实现必然 ≥ 240ms，并行约 100ms。
 */
class AggregationControllerTest {

    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    private final AggregationController controller =
            new AggregationController(new AsyncOrchestrator(executor), new DemoRemoteService());

    @Test
    @DisplayName("聚合返回三块数据，顺序与商品/库存/评论对应")
    void aggregatesThreeDownstreamsInOrder() {
        ProductDetail detail = controller.detail(1L);

        assertThat(detail.product().id()).isEqualTo(1L);
        assertThat(detail.product().name()).isEqualTo("示例商品-1");
        assertThat(detail.stock().available()).isEqualTo(25);
        assertThat(detail.reviews()).hasSize(2);
        assertThat(detail.reviews().get(0).score()).isEqualTo(5);
        assertThat(detail.reviews().get(1).user()).isEqualTo("u2");
    }

    @Test
    @DisplayName("三路并行：总耗时明显小于串行的 240ms")
    void runsDownstreamsInParallel() {
        ProductDetail detail = controller.detail(2L);

        // 并行约 100ms；只要没退化成串行（≥240ms）就说明编排生效。上限放宽到 500ms 避免慢机器误报
        assertThat(detail.costMillis())
                .as("并行耗时应显著低于三路之和 240ms")
                .isLessThan(240L)
                .isGreaterThanOrEqualTo(50L);
    }
}