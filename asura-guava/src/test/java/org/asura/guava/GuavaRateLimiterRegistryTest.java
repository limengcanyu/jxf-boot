package org.asura.guava;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 令牌桶注册表的并发语义：同一 key 共用桶、不同 key 互不影响、不会重复创建。
 *
 * <p>关于 {@link #REJECT_WAIT_MS}：期望"被拒"的调用不能传 0。桶速率是 1 个/秒，
 * 传 0 时判定成立的前提是"两次调用间隔小于 1 秒"——而带覆盖率 agent 插桩后，
 * 这个类首次调用要触发 Guava 与 JaCoCo 的类加载，整类耗时能到 1 秒以上，
 * 令牌在此期间再生，断言随之变成 true。改成"最多等 100 毫秒"把判据从
 * "调用足够快"换成"100 毫秒内等不到令牌"，与机器快慢无关（量级差 10 倍），
 * 语义上仍然是在验证限流生效，不是放宽断言。
 */
class GuavaRateLimiterRegistryTest {

    /** 期望被限流的调用愿意等多久；远小于 1 秒的令牌再生周期。 */
    private static final long REJECT_WAIT_MS = 100;

    private final GuavaRateLimiterRegistry registry = new GuavaRateLimiterRegistry();

    @Test
    @DisplayName("同一 key 第一次放行，紧接着的第二次被拒绝")
    void allowsFirstThenRejectsSecond() {
        assertThat(registry.tryAcquire("order-query", 1, 0, TimeUnit.MILLISECONDS)).isTrue();
        assertThat(registry.tryAcquire("order-query", 1, REJECT_WAIT_MS, TimeUnit.MILLISECONDS)).isFalse();
    }

    @Test
    @DisplayName("不同 key 各自独立计数")
    void isolatesDifferentKeys() {
        assertThat(registry.tryAcquire("a", 1, 0, TimeUnit.MILLISECONDS)).isTrue();
        assertThat(registry.tryAcquire("a", 1, REJECT_WAIT_MS, TimeUnit.MILLISECONDS)).isFalse();
        assertThat(registry.tryAcquire("b", 1, 0, TimeUnit.MILLISECONDS))
                .as("另一个 key 不应该被 a 的消耗影响")
                .isTrue();
    }

    @Test
    @DisplayName("同一 key 第二次传入不同速率时复用原桶，不会按新速率放行")
    void reusesLimiterForSameKey() {
        assertThat(registry.tryAcquire("reuse", 1, 0, TimeUnit.MILLISECONDS)).isTrue();

        assertThat(registry.tryAcquire("reuse", 1000, REJECT_WAIT_MS, TimeUnit.MILLISECONDS))
                .as("如果按 1000/s 新建了桶，这里会放行，说明桶被复用了")
                .isFalse();
        assertThat(registry.size()).isEqualTo(1);
    }
}
