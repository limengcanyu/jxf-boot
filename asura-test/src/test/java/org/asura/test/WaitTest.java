package org.asura.test;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 轮询等待的行为。
 *
 * <p>这个工具被十几个 IT 依赖，一旦"超时了却不报错"或"条件还没成立就返回"，
 * 表现为远处的用例偶发失败，很难查。所以这里把四种结局都钉住。
 */
class WaitTest {

    @Test
    void returnsImmediatelyWhenConditionAlreadyHolds() {
        long start = System.nanoTime();

        Wait.until(() -> true, Duration.ofSeconds(5), "不该超时");

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(1));
    }

    @Test
    void pollsUntilConditionBecomesTrue() {
        long start = System.nanoTime();
        AtomicInteger calls = new AtomicInteger();

        Wait.until(() -> {
            calls.incrementAndGet();
            return System.nanoTime() - start > Duration.ofMillis(120).toNanos();
        }, Duration.ofSeconds(5), "条件应当成立");

        // 真在轮询，不是"查一次就返回"
        assertThat(calls.get()).isGreaterThanOrEqualTo(2);
    }

    @Test
    void throwsAssertionErrorCarryingMessageWhenTimedOut() {
        assertThatThrownBy(() -> Wait.until(() -> false, Duration.ofMillis(120), "订单事件没有被消费"))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("等待超时")
                .hasMessageContaining("120ms")
                .hasMessageContaining("订单事件没有被消费");
    }

    @Test
    void interruptedWaitFailsInsteadOfSpinning() {
        Thread.currentThread().interrupt();
        try {
            assertThatThrownBy(() -> Wait.until(() -> false, Duration.ofSeconds(5), "不会成立"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("中断");
        } finally {
            // 清掉标志，否则后续用例里任何阻塞调用都会立刻抛中断异常
            Thread.interrupted();
        }
    }

    @Test
    void zeroTimeoutStillChecksOnceBeforeFailing() {
        AtomicInteger calls = new AtomicInteger();

        // 循环条件一次都不满足，必须靠循环外那次检查救回来，而不是"0ms 就直接判超时"
        Wait.until(() -> {
            calls.incrementAndGet();
            return true;
        }, Duration.ZERO, "第一次检查就该成立");

        assertThat(calls.get()).isEqualTo(1);
    }
}
