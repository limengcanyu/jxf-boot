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
    @DisplayName("finish 只把并发数减 1，不能直接归零：否则重入的第三次会漏记")
    void finishDecrementsByOne() {
        recorder.onStart("job");
        recorder.onStart("job");   // 并发 2，峰值 2
        recorder.onFinish("job", Instant.now(), 1, 1, 0, null);   // 回落到 1
        recorder.onStart("job");
        recorder.onStart("job");   // 真实并发 3

        // 归零的实现会把这两个 onStart 只算到 2，峰值失真 → 重入告警永远不响
        assertThat(recorder.maxConcurrent("job")).isEqualTo(3);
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
    @DisplayName("clear 时还有任务在跑：峰值基线按当前并发重建，不能丢成 0")
    void clearRebuildsBaselineFromRunning() {
        recorder.onStart("job");   // 还没 finish，并发数仍是 1

        recorder.clear();

        // clear 只清历史；把 running 里"还在跑的那个 1"重放成峰值基线，
        // 删掉这段重放的话，正在重入的任务会显示成"从未并发过"
        assertThat(recorder.maxConcurrent("job")).isEqualTo(1);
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
