package org.asura.sse.connection;

import org.asura.sse.config.SseProperties;
import org.asura.sse.domain.SseEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 回放缓冲的纯单元测试：断线补发靠它，补错一条客户端就会看到重复或丢失的状态。
 */
class EventReplayBufferTest {

    private EventReplayBuffer buffer(int capacity) {
        return new EventReplayBuffer(new SseProperties(
                Duration.ofMinutes(5), Duration.ofSeconds(15), capacity, List.of("*")));
    }

    @Test
    @DisplayName("事件 id 从 1 开始单调递增，是浏览器 Last-Event-ID 的基础")
    void idsAreMonotonic() {
        EventReplayBuffer buffer = buffer(10);

        SseEvent first = buffer.next("orders", "order-status", "A");
        SseEvent second = buffer.next("orders", "order-status", "B");

        assertThat(first.id()).isEqualTo(1L);
        assertThat(second.id()).isEqualTo(2L);
        assertThat(buffer.currentSequence()).isEqualTo(2L);
    }

    @Test
    @DisplayName("容量满了淘汰最旧的，补发范围因此有上限")
    void oldestEventsAreEvicted() {
        EventReplayBuffer buffer = buffer(3);
        for (int i = 0; i < 5; i++) {
            buffer.next("orders", "order-status", i);
        }

        assertThat(buffer.size()).isEqualTo(3);
        // 只剩 id 3、4、5
        assertThat(buffer.after(0)).extracting(SseEvent::id).containsExactly(3L, 4L, 5L);
    }

    @Test
    @DisplayName("after(lastEventId) 严格取之后的事件，不含该 id 本身")
    void afterReturnsEventsStrictlyGreater() {
        EventReplayBuffer buffer = buffer(10);
        buffer.next("orders", "order-status", "A");
        buffer.next("orders", "order-status", "B");
        buffer.next("orders", "order-status", "C");

        assertThat(buffer.after(1)).extracting(SseEvent::id).containsExactly(2L, 3L);
        assertThat(buffer.after(3)).isEmpty();
        assertThat(buffer.after(0)).hasSize(3);
    }

    @Test
    @DisplayName("hasGap：只有缓冲最老之前才算缺口，首次连接与空缓冲都不算")
    void hasGapDetectsEvictedRange() {
        EventReplayBuffer buffer = buffer(3);
        assertThat(buffer.hasGap(0)).as("首次连接没有 Last-Event-ID").isFalse();
        assertThat(buffer.firstId()).isZero();

        for (int i = 0; i < 5; i++) {
            buffer.next("orders", "order-status", i);
        }

        assertThat(buffer.firstId()).as("只剩 3、4、5").isEqualTo(3L);
        assertThat(buffer.hasGap(0)).as("lastEventId 为 0 同样是首次连接：缓冲非空、最老已是 3，也不能把「不补发」报成缺口")
                .isFalse();
        assertThat(buffer.hasGap(2)).as("要的是 3，缓冲里还有，没缺口").isFalse();
        assertThat(buffer.hasGap(1)).as("要的是 2，已经被淘汰").isTrue();
        assertThat(buffer.hasGap(5)).as("已经追平").isFalse();

        buffer.clear();
        assertThat(buffer.hasGap(1)).as("空缓冲没有可补的，也不该谎报缺口").isFalse();
    }

    @Test
    @DisplayName("isAhead：客户端 id 超过本实例最大序号（重启归零 / 串到别的节点）要能识别")
    void isAheadDetectsWatermarkFromAnotherInstance() {
        EventReplayBuffer buffer = buffer(10);
        assertThat(buffer.isAhead(0)).as("== 0 是首次连接").isFalse();
        assertThat(buffer.isAhead(1)).as("序号还没产生过，1 已经是未来").isTrue();

        buffer.next("orders", "order-status", "A");
        buffer.next("orders", "order-status", "B");

        assertThat(buffer.isAhead(2)).as("追平不算超前").isFalse();
        assertThat(buffer.isAhead(1)).as("落后不算超前").isFalse();
        assertThat(buffer.isAhead(99)).as("服务重启后客户端还揣着上一轮的 id").isTrue();

        buffer.clear();
        assertThat(buffer.isAhead(1)).as("清空后序号归零，任何正 id 都是未来").isTrue();
    }

    @Test
    @DisplayName("清空后序号归零，缓存里没有残留")
    void clearResetsEverything() {
        EventReplayBuffer buffer = buffer(10);
        buffer.next("orders", "order-status", "A");

        buffer.clear();

        assertThat(buffer.size()).isZero();
        assertThat(buffer.currentSequence()).isZero();
        assertThat(buffer.after(0)).isEmpty();
    }
}