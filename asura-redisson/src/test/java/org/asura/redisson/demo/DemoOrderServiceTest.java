package org.asura.redisson.demo;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 注解锁示例业务。直接 new 调用（不经过代理），验证的是业务行为本身。
 *
 * <p>锁语义由切面负责，这里只保证：返回值能标识"哪次调用、哪个实例处理的"，
 * 这是多实例下肉眼确认串行执行的关键信息。
 */
class DemoOrderServiceTest {

    private final DemoOrderService service = new DemoOrderService();

    @Test
    @DisplayName("支付返回订单号与执行实例标识，耗时不低于模拟的 300ms")
    void payReturnsInstanceTag() {
        long start = System.currentTimeMillis();

        String result = service.pay("o-1");

        long cost = System.currentTimeMillis() - start;
        assertThat(result).startsWith("paid o-1 by ").hasSizeGreaterThan("paid o-1 by ".length());
        assertThat(cost).isGreaterThanOrEqualTo(280);
    }

    @Test
    @DisplayName("两次调用的实例标识不同（每次生成新的短 id）")
    void eachCallHasItsOwnTag() {
        String first = service.pay("o-1");
        String second = service.pay("o-1");

        assertThat(first).isNotEqualTo(second);
        assertThatCode(() -> service.pay("o-2")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("线程已被中断时，模拟耗时立即失败并抛出 IllegalStateException，同时恢复中断标记")
    void interruptedCallFailsFast() {
        Thread.currentThread().interrupt();

        assertThatThrownBy(() -> service.pay("o-3"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("中断")
                .hasCauseInstanceOf(InterruptedException.class);

        // 方法内重新置位了中断标记
        assertThat(Thread.currentThread().isInterrupted()).isTrue();
        Thread.interrupted();
    }
}