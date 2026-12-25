package org.asura.arthas.service;

import java.util.List;

import org.asura.arthas.config.DemoProperties;
import org.asura.arthas.domain.Money;
import org.asura.arthas.domain.OrderLine;
import org.asura.arthas.domain.Quote;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 定价规则：三档折扣（0 / 10% / 15%），边界值必须踩一遍——
 * 5 件和 4 件的差别就是"有没有 15% 折扣"，写错 {@code >=} 只有边界用例能发现。
 */
class PricingServiceTest {

    private final PricingService pricingService = new PricingService(new DemoProperties(0));

    @Test
    void appliesNoDiscountBelowThreeItems() {
        Quote quote = pricingService.quote(List.of(new OrderLine("A-1", new Money(1999), 2)));

        assertThat(quote.itemCount()).isEqualTo(2);
        assertThat(quote.discountPercent()).isZero();
        assertThat(quote.subtotal().cents()).isEqualTo(3998);
        assertThat(quote.total().cents()).isEqualTo(3998);
    }

    @Test
    @DisplayName("配了延迟就真的等：延迟算术改成除法、或干脆不 park，只有计时能发现")
    void quoteHonoursConfiguredLatency() {
        // 这个配置项的唯一作用就是让请求变慢（给 trace/stack 演示看的），没有返回值也没有状态，
        // 所以观测手段只有墙钟。只断言"至少多少"这一侧：反方向断言"不许超过多少"才会 flaky。
        //
        // 但单次 50ms 的断言本身在 runner 上也不牢——首次调用的冷加载类、JIT 开销就能顶到 45ms，
        // 删掉 parkNanos 也照样绿（asura-redis-reactive 就是这么漏的，见 run 51736287013）。
        // 改成连续 6 次、看总耗时：真 park 时下限 300ms，变异后只剩框架开销，差一个数量级。
        PricingService slow = new PricingService(new DemoProperties(50));
        List<OrderLine> lines = List.of(new OrderLine("A-1", new Money(1999), 1));
        int rounds = 6;

        long start = System.nanoTime();
        for (int i = 0; i < rounds; i++) {
            slow.quote(lines);
        }
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;

        assertThat(elapsedMs)
                .as("配了 50ms 延迟、连调 %d 次，实际只等了 %d ms，说明延迟没生效", rounds, elapsedMs)
                .isGreaterThanOrEqualTo(250);
    }

    @Test
    void appliesTenPercentAtThreeItems() {
        Quote quote = pricingService.quote(List.of(new OrderLine("A-1", new Money(1000), 3)));

        assertThat(quote.discountPercent()).isEqualTo(10);
        assertThat(quote.total().cents()).isEqualTo(2700);
    }

    @Test
    void appliesFifteenPercentAtFiveItems() {
        Quote quote = pricingService.quote(List.of(
                new OrderLine("A-1", new Money(1999), 3),
                new OrderLine("B-2", new Money(500), 2)));

        assertThat(quote.itemCount()).isEqualTo(5);
        assertThat(quote.discountPercent()).isEqualTo(15);
        assertThat(quote.subtotal().cents()).isEqualTo(6997);
        assertThat(quote.total().cents()).isEqualTo(5948);
    }

    @Test
    void countsItemsAcrossLinesNotLines() {
        // 两行各 2 件 → 4 件，落在 10% 档，而不是按"两行"算成 0 折扣
        Quote quote = pricingService.quote(List.of(
                new OrderLine("A-1", new Money(1000), 2),
                new OrderLine("B-2", new Money(1000), 2)));

        assertThat(quote.discountPercent()).isEqualTo(10);
        assertThat(quote.total().cents()).isEqualTo(3600);
    }

    @Test
    void rejectsEmptyLines() {
        assertThatThrownBy(() -> pricingService.quote(List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("至少需要一行");
        assertThatThrownBy(() -> pricingService.quote(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void stillQuotesCorrectlyWithConfiguredLatency() {
        // 演示用的可控延迟：配了延迟也要算出同样的钱，等待不能改变结果
        PricingService slow = new PricingService(new DemoProperties(1));

        Quote quote = slow.quote(List.of(new OrderLine("A-1", new Money(1999), 3)));

        assertThat(quote.discountPercent()).isEqualTo(10);
        assertThat(quote.subtotal().cents()).isEqualTo(5997);
        assertThat(quote.total().cents()).isEqualTo(5398);
    }

    @Test
    void discountPercentIsPureFunction() {
        assertThat(pricingService.discountPercent(1)).isZero();
        assertThat(pricingService.discountPercent(3)).isEqualTo(10);
        assertThat(pricingService.discountPercent(4)).isEqualTo(10);
        assertThat(pricingService.discountPercent(5)).isEqualTo(15);
        assertThat(pricingService.discountPercent(100)).isEqualTo(15);
    }
}
