package org.asura.async.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 失败记录器：断言"记了什么"而不是"打了日志"。
 */
class AsyncFailureRecorderTest {

    private Method method() throws NoSuchMethodException {
        return String.class.getMethod("length");
    }

    @Test
    @DisplayName("记录内容包含方法名、异常类型与消息——线上排查全靠这三样")
    void recordKeepsMethodAndCause() throws Exception {
        AsyncFailureRecorder recorder = new AsyncFailureRecorder();

        recorder.record(new IllegalStateException("审计落库失败"), method(), "order-1");

        assertThat(recorder.snapshot()).containsExactly("length -> IllegalStateException: 审计落库失败");
    }

    @Test
    @DisplayName("snapshot 是只读副本：调用方改它不能影响记录器内部")
    void snapshotIsImmutableCopy() throws Exception {
        AsyncFailureRecorder recorder = new AsyncFailureRecorder();
        recorder.record(new RuntimeException("x"), method());

        assertThatThrownBy(() -> recorder.snapshot().add("hack"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(recorder.snapshot()).hasSize(1);
    }

    @Test
    @DisplayName("多条失败按发生顺序累积，clear 清空")
    void accumulatesAndClears() throws Exception {
        AsyncFailureRecorder recorder = new AsyncFailureRecorder();
        recorder.record(new RuntimeException("a"), method());
        recorder.record(new RuntimeException("b"), method());

        assertThat(recorder.snapshot()).hasSize(2);

        recorder.clear();
        assertThat(recorder.snapshot()).isEmpty();
    }

    @Test
    @DisplayName("失败刷屏时只留最近 100 条明细，计数器仍记全量")
    void keepsOnlyLatestHundredButCountsAll() throws Exception {
        AsyncFailureRecorder recorder = new AsyncFailureRecorder();
        for (int i = 0; i < 150; i++) {
            recorder.record(new IllegalStateException("第 " + i + " 次"), method());
        }

        assertThat(recorder.snapshot())
                .as("无界 list 本身就是内存泄漏，只保留故障窗口内的明细")
                .hasSize(AsyncFailureRecorder.MAX_RETAINED);
        assertThat(recorder.snapshot().get(AsyncFailureRecorder.MAX_RETAINED - 1))
                .contains("第 149 次");
        assertThat(recorder.totalFailures()).isEqualTo(150);
    }

    @Test
    @DisplayName("clear 同时清空明细与总数")
    void clearResetsTotalToo() throws Exception {
        AsyncFailureRecorder recorder = new AsyncFailureRecorder();
        recorder.record(new RuntimeException("x"), method());

        recorder.clear();

        assertThat(recorder.snapshot()).isEmpty();
        assertThat(recorder.totalFailures()).isZero();
    }
}
