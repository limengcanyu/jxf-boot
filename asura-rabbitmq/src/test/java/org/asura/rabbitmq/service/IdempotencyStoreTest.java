package org.asura.rabbitmq.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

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
        // 非零的 size 也要断言：只断言 isZero() 时，把 size() 写成 `return 0` 照样全绿
        assertThat(store.size()).isEqualTo(1);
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

    @Test
    @DisplayName("超过 24 小时的记录会被清理，十分钟内的新记录留下")
    @SuppressWarnings("unchecked")
    void staleEntriesArePurged() {
        Map<String, Instant> processed = processed();
        processed.put("stale", Instant.now().minus(Duration.ofHours(25)));
        processed.put("fresh", Instant.now());
        // 把 lastPurge 拨回 11 分钟前，下一次查询就会触发清理
        backdateLastPurge(Duration.ofMinutes(11));

        assertThat(store.isProcessed("another")).isFalse();

        assertThat(processed).doesNotContainKey("stale").containsKey("fresh");
    }

    @Test
    @DisplayName("记录过期但还没到清理时间：照样不算重复，重投能重新处理")
    @SuppressWarnings("unchecked")
    void expiredButNotYetPurgedIsNotDuplicate() {
        Map<String, Instant> processed = processed();
        // 25 小时前处理过，但 lastPurge 是"刚刚"，这次调用不会触发清理
        processed.put("old", Instant.now().minus(Duration.ofHours(25)));

        // 24 小时是"消息可能重投"的时间窗上限：过了这个点，重投的消息必须能重新处理，
        // 不能因为它还躺在 map 里就被当成重复直接 ack（那就等于丢消息）
        assertThat(store.isProcessed("old")).isFalse();
        // 且没有被顺手删掉——清理是十分钟一次的定时杂活，不是查询的副作用
        assertThat(processed).containsKey("old");
    }

    @Test
    @DisplayName("十分钟内不重复清理：两次查询之间只扫一遍表")
    void purgeRunsAtMostOncePerInterval() {
        processed().put("stale", Instant.now().minus(Duration.ofHours(25)));
        backdateLastPurge(Duration.ofMinutes(11));
        store.isProcessed("warm-up");
        long afterFirst = lastPurge();

        // 再塞一条过期记录，立刻查询：这次不该再扫表（lastPurge 已经刷新）
        processed().put("stale-2", Instant.now().minus(Duration.ofHours(25)));
        store.isProcessed("warm-up");

        assertThat(lastPurge()).isEqualTo(afterFirst);
        assertThat(processed()).containsKey("stale-2");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Instant> processed() {
        return (Map<String, Instant>) ReflectionTestUtils.getField(store, "processed");
    }

    private void backdateLastPurge(Duration ago) {
        ReflectionTestUtils.setField(store, "lastPurge", System.currentTimeMillis() - ago.toMillis());
    }

    private long lastPurge() {
        return (Long) ReflectionTestUtils.getField(store, "lastPurge");
    }
}