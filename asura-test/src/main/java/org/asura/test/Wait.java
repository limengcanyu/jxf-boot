package org.asura.test;

import java.time.Duration;
import java.util.function.BooleanSupplier;

/**
 * 轮询等待，用于验证"异步最终一致"的场景（消息消费、缓存失效等）。
 *
 * <p>没有引入 Awaitility 是为了不再多一个测试依赖；需要更复杂的重试策略时再换。</p>
 */
public final class Wait {

    private Wait() {
    }

    /**
     * 反复检查条件直到成立或超时。
     *
     * @param condition 条件
     * @param timeout   最长等待时间
     * @param message   超时后的断言消息
     */
    public static void until(BooleanSupplier condition, Duration timeout, String message) {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            sleep(50);
        }
        if (!condition.getAsBoolean()) {
            throw new AssertionError("等待超时(" + timeout.toMillis() + "ms): " + message);
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("等待被中断", e);
        }
    }
}
