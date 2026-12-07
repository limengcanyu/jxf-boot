package org.asura.guava;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 令牌桶注册表的并发语义：同一 key 共用桶、不同 key 互不影响、不会重复创建。
 */
class GuavaRateLimiterRegistryTest {

    private final GuavaRateLimiterRegistry registry = new GuavaRateLimiterRegistry();

    @Test
    @DisplayName("同一 key 第一次放行，紧接着的第二次被拒绝")
    void allowsFirstThenRejectsSecond() {
        assertThat(registry.tryAcquire("order-query", 1, 0, TimeUnit.MILLISECONDS)).isTrue();
        assertThat(registry.tryAcquire("order-query", 1, 0, TimeUnit.MILLISECONDS)).isFalse();
    }

    @Test
    @DisplayName("不同 key 各自独立计数")
    void isolatesDifferentKeys() {
        assertThat(registry.tryAcquire("a", 1, 0, TimeUnit.MILLISECONDS)).isTrue();
        assertThat(registry.tryAcquire("a", 1, 0, TimeUnit.MILLISECONDS)).isFalse();
        assertThat(registry.tryAcquire("b", 1, 0, TimeUnit.MILLISECONDS))
                .as("另一个 key 不应该被 a 的消耗影响")
                .isTrue();
    }

    @Test
    @DisplayName("同一 key 第二次传入不同速率时复用原桶，不会按新速率放行")
    void reusesLimiterForSameKey() {
        assertThat(registry.tryAcquire("reuse", 1, 0, TimeUnit.MILLISECONDS)).isTrue();

        assertThat(registry.tryAcquire("reuse", 1000, 0, TimeUnit.MILLISECONDS))
                .as("如果按 1000/s 新建了桶，这里会放行，说明桶被复用了")
                .isFalse();
        assertThat(registry.size()).isEqualTo(1);
    }
}
