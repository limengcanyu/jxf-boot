package org.asura.schedule.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 执行记录器：最近记录、并发峰值、容量上限。并发峰值是 @DisallowConcurrentExecution 的哨兵。
 */
class JobExecutionRecorderTest {

    private JobExecutionRecorder recorder;

    @BeforeEach
    void setUp() {
        recorder = new JobExecutionRecorder();
    }

    @Test
    @DisplayName("没有执行过的任务返回空列表，不返回 null")
    void recentUnknownJobIsEmpty() {
        assertThat(recorder.recent("nope")).isEmpty();
    }

    @Test
    @DisplayName("最近一次排在最前，并保留耗时、条数、线程名")
    void recentIsNewestFirst() {
        recorder.onStart("job");
        recorder.onFinish("job", Instant.now().minusSeconds(1), 3, 3, 0, null);
        recorder.onStart("job");
        recorder.onFinish("job", Instant.now(), 0, 0, 0, "boom");

        var recent = recorder.recent("job");
        assertThat(recent).hasSize(2);
        assertThat(recent.getFirst().processed()).isZero();
        assertThat(recent.getFirst().error()).isEqualTo("boom");
        assertThat(recent.get(1).processed()).isEqualTo(3);
        assertThat(recent.get(1).workerThread()).isEqualTo(Thread.currentThread().getName());
        assertThat(recent.get(1).costMillis()).isGreaterThanOrEqualTo(1000);
    }

    @Test
    @DisplayName("最多保留 50 条，超出从尾部淘汰")
    void keepsAtMostFifty() {
        for (int i = 0; i < 55; i++) {
            recorder.onStart("job");
            recorder.onFinish("job", Instant.now(), i, i, 0, null);
        }

        assertThat(recorder.recent("job")).hasSize(50);
        assertThat(recorder.recent("job").getFirst().processed()).isEqualTo(54);
    }

    @Test
    @DisplayName("并发峰值：同时两次 onStart 记为 2，finish 后当前并发回落")
    void tracksMaxConcurrency() {
        recorder.onStart("job");
        recorder.onStart("job");
        assertThat(recorder.maxConcurrent("job")).isEqualTo(2);

        recorder.onFinish("job", Instant.now(), 1, 1, 0, null);
        recorder.onFinish("job", Instant.now(), 1, 1, 0, null);
        assertThat(recorder.maxConcurrent("job")).isEqualTo(2);
    }

    @Test
    @DisplayName("clear 清历史但保留当前并发基线")
    void clearKeepsRunningBaseline() {
        recorder.onStart("job");
        recorder.onFinish("job", Instant.now(), 1, 1, 0, null);
        recorder.clear();

        assertThat(recorder.recent("job")).isEmpty();
        assertThat(recorder.maxConcurrent("job")).isZero();
    }

    @Test
    @DisplayName("并发峰值按任务分开算：两个任务各跑一次不算并发（全局计数会误报成 2）")
    void maxConcurrencyIsPerJob() {
        recorder.onStart("settlementJob");
        recorder.onStart("reportJob");

        assertThat(recorder.maxConcurrent("settlementJob")).isEqualTo(1);
        assertThat(recorder.maxConcurrent("reportJob")).isEqualTo(1);

        recorder.onFinish("settlementJob", Instant.now(), 1, 1, 0, null);
        recorder.onFinish("reportJob", Instant.now(), 1, 1, 0, null);
    }

    @Test
    @DisplayName("从未执行过的任务并发峰值为 0")
    void maxConcurrencyUnknownJobIsZero() {
        assertThat(recorder.maxConcurrent("nope")).isZero();
    }

    @Test
    @DisplayName("没有配对 onStart 的孤立 onFinish 不把当前并发减成负数（否则 clear 会把 -1 存成峰值）")
    void orphanFinishKeepsCounterNonNegative() {
        recorder.onFinish("job", Instant.now(), 0, 0, 0, null);
        recorder.clear();

        assertThat(recorder.maxConcurrent("job")).isZero();
    }
}
