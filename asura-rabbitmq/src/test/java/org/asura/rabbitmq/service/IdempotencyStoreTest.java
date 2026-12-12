package org.asura.rabbitmq.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 幂等存储的纯单元测试。
 */
class IdempotencyStoreTest {

    private final IdempotencyStore store = new IdempotencyStore();

    @Test
    @DisplayName("标记成功后同一 messageId 才算重复")
    void shouldTreatProcessedIdAsDuplicate() {
        assertThat(store.isProcessed("msg-1")).isFalse();

        store.markProcessed("msg-1");

        assertThat(store.isProcessed("msg-1")).isTrue();
        assertThat(store.isProcessed("msg-2")).isFalse();
    }

    @Test
    @DisplayName("处理失败（未标记）时重试不会被当成重复")
    void shouldNotMarkWhenFailure() {
        assertThat(store.isProcessed("msg-1")).isFalse();
        // 模拟业务抛异常：没有调用 markProcessed
        assertThat(store.isProcessed("msg-1")).isFalse();
        assertThat(store.size()).isZero();
    }

    @Test
    @DisplayName("没有 messageId 时一律放行，避免丢消息")
    void shouldPassThroughWhenIdMissing() {
        assertThat(store.isProcessed(null)).isFalse();
        assertThat(store.isProcessed("  ")).isFalse();
        store.markProcessed(null);
        store.markProcessed("  ");
        assertThat(store.size()).isZero();
    }
}
