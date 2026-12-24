package org.asura.completablefuture.controller;

import org.asura.completablefuture.dto.Product;
import org.asura.completablefuture.dto.ProductDetail;
import org.asura.completablefuture.dto.Review;
import org.asura.completablefuture.dto.Stock;
import org.asura.completablefuture.service.AsyncOrchestrator;
import org.asura.completablefuture.service.DemoRemoteService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 聚合接口的单元测试：不启 Spring，直接构造 controller。
 *
 * <p>"并行真的生效"这条断言不用耗时来证明：以前是断言总耗时 &lt; 240ms（三路之和），
 * 但 jacoco 插桩、CI 上的并发负载都会让 240ms 这种绝对阈值抖动——1.6.6 体检时就实测到
 * 334ms 被误判成退化。现在改成三路在途计数：串行实现峰值只能是 1，并发执行峰值必然是 3，
 * 与时序、机器快慢、负载都无关。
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
        // 耗时是"现在 - 开始"的差值：写成加法会变成一个以 epoch 毫秒计的天文数字
        assertThat(detail.costMillis())
                .as("聚合耗时必须是正的小数值（并行三段约 100ms），不是 epoch 相加")
                .isBetween(0L, 2_000L);
    }

    @Test
    @DisplayName("三路并行：三个下游同时在途（峰值 3），而不是一个等一个")
    void runsDownstreamsInParallel() {
        TrackingRemoteService downstream = new TrackingRemoteService();
        AggregationController parallelController =
                new AggregationController(new AsyncOrchestrator(executor), downstream);

        ProductDetail detail = parallelController.detail(2L);

        assertThat(detail.product().id()).isEqualTo(2L);
        assertThat(downstream.peakInFlight.get())
                .as("三路下游应同时在途；串行编排时峰值只会是 1")
                .isEqualTo(3);
    }

    /**
     * 记录"同时在途"的下游桩：三个查询各占 80/100/60ms，三路并发时必然重叠。
     * 只用于证明并发性，返回值与真实下游保持一致。
     */
    private static final class TrackingRemoteService extends DemoRemoteService {

        private final AtomicInteger inFlight = new AtomicInteger();
        private final AtomicInteger peakInFlight = new AtomicInteger();

        @Override
        public Product queryProduct(Long productId) {
            return track(() -> super.queryProduct(productId));
        }

        @Override
        public Stock queryStock(Long productId) {
            return track(() -> super.queryStock(productId));
        }

        @Override
        public List<Review> queryReviews(Long productId) {
            return track(() -> super.queryReviews(productId));
        }

        private <T> T track(java.util.function.Supplier<T> call) {
            int now = inFlight.incrementAndGet();
            peakInFlight.accumulateAndGet(now, Math::max);
            try {
                return call.get();
            } finally {
                inFlight.decrementAndGet();
            }
        }
    }
}
