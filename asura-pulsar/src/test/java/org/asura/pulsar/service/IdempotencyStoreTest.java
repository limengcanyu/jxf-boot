package org.asura.pulsar.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 幂等表：按序号单调推进，重复和迟到都丢。
 */
class IdempotencyStoreTest {

    @Test
    @DisplayName("首次出现的事件被接受并推进序号")
    void shouldAcceptFirstEvent() {
        IdempotencyStore store = new IdempotencyStore();

        assertThat(store.accept("A1", 1)).isTrue();
        assertThat(store.lastAcceptedSequence("A1")).isEqualTo(1);
        assertThat(store.acceptedCount()).isEqualTo(1);
        assertThat(store.droppedCount()).isZero();
    }

    @Test
    @DisplayName("同序号重复投递被丢弃")
    void shouldDropDuplicate() {
        IdempotencyStore store = new IdempotencyStore();
        store.accept("A1", 3);

        assertThat(store.accept("A1", 3)).isFalse();
        assertThat(store.droppedCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("迟到的小序号被丢弃，不会把水位拉回去")
    void shouldDropLateEventWithoutRewinding() {
        IdempotencyStore store = new IdempotencyStore();
        store.accept("A1", 5);

        assertThat(store.accept("A1", 2)).isFalse();
        assertThat(store.lastAcceptedSequence("A1")).isEqualTo(5);
    }

    @Test
    @DisplayName("不同业务键互不影响")
    void shouldIsolateKeys() {
        IdempotencyStore store = new IdempotencyStore();

        assertThat(store.accept("A1", 1)).isTrue();
        assertThat(store.accept("A2", 1)).isTrue();
        assertThat(store.acceptedCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("没有记录时水位为 0")
    void shouldReturnZeroForUnknownKey() {
        assertThat(new IdempotencyStore().lastAcceptedSequence("unknown")).isZero();
    }

    @Test
    @DisplayName("clear 把水位和计数一起清掉")
    void shouldClearEverything() {
        IdempotencyStore store = new IdempotencyStore();
        store.accept("A1", 1);
        store.accept("A1", 1);

        store.clear();

        assertThat(store.lastAcceptedSequence("A1")).isZero();
        assertThat(store.acceptedCount()).isZero();
        assertThat(store.droppedCount()).isZero();
    }
}