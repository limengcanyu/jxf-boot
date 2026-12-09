package org.asura.rocketmq.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.asura.rocketmq.domain.ParcelTrace;
import org.asura.rocketmq.domain.TraceStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 判重是这个模块的核心：顺序消费只保证「按顺序处理」，不保证「不重复」。
 */
class TraceProjectionTest {

    private TraceProjection projection;

    @BeforeEach
    void setUp() {
        projection = new TraceProjection();
    }

    private static ParcelTrace trace(String waybillNo, int sequence) {
        return new ParcelTrace(waybillNo, sequence, TraceStatus.IN_TRANSIT, "南阳", 1_700_000_000_000L + sequence);
    }

    @Test
    @DisplayName("首条轨迹建立时间线")
    void shouldAcceptFirstTrace() {
        assertThat(projection.apply(trace("WB-1", 1))).isTrue();

        assertThat(projection.find("WB-1")).hasValueSatisfying(timeline -> {
            assertThat(timeline.size()).isEqualTo(1);
            assertThat(timeline.lastSequence()).isEqualTo(1);
        });
    }

    @Test
    @DisplayName("序号递增的轨迹依次追加")
    void shouldAppendIncreasingSequences() {
        projection.apply(trace("WB-1", 1));
        projection.apply(trace("WB-1", 2));
        projection.apply(trace("WB-1", 3));

        assertThat(projection.find("WB-1").orElseThrow().size()).isEqualTo(3);
        assertThat(projection.acceptedCount()).isEqualTo(3);
        assertThat(projection.skippedDuplicateCount()).isZero();
    }

    @Test
    @DisplayName("重复序号被忽略，计数落到 skippedDuplicates")
    void shouldIgnoreDuplicateSequence() {
        projection.apply(trace("WB-1", 1));

        assertThat(projection.apply(trace("WB-1", 1))).isFalse();

        assertThat(projection.find("WB-1").orElseThrow().size()).isEqualTo(1);
        assertThat(projection.acceptedCount()).isEqualTo(1);
        assertThat(projection.skippedDuplicateCount()).isEqualTo(1);
        assertThat(projection.skippedOutOfOrderCount()).isZero();
    }

    @Test
    @DisplayName("序号回退被忽略，不会把已经过去的轨迹写回时间线")
    void shouldIgnoreOlderSequence() {
        projection.apply(trace("WB-1", 3));

        assertThat(projection.apply(trace("WB-1", 2))).isFalse();

        assertThat(projection.find("WB-1").orElseThrow().lastSequence()).isEqualTo(3);
        assertThat(projection.skippedOutOfOrderCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("不同运单互不干扰，各管各的序号")
    void shouldKeepWaybillsIndependent() {
        projection.apply(trace("WB-1", 1));
        projection.apply(trace("WB-2", 1));

        assertThat(projection.all()).hasSize(2);
        assertThat(projection.acceptedCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("并发投递同一条轨迹，只有一次被接受")
    void shouldAcceptExactlyOnceUnderConcurrency() throws Exception {
        ParcelTrace duplicate = trace("WB-1", 1);
        int threads = 16;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return projection.apply(duplicate);
                }));
            }
            start.countDown();

            int accepted = 0;
            for (Future<Boolean> result : results) {
                if (result.get(10, TimeUnit.SECONDS)) {
                    accepted++;
                }
            }
            assertThat(accepted).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }

        assertThat(projection.find("WB-1").orElseThrow().size()).isEqualTo(1);
        assertThat(projection.acceptedCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("clear 把时间线与计数一起重置")
    void shouldResetOnClear() {
        projection.apply(trace("WB-1", 1));
        projection.apply(trace("WB-1", 1));

        projection.clear();

        assertThat(projection.find("WB-1")).isEmpty();
        assertThat(projection.acceptedCount()).isZero();
        assertThat(projection.skippedDuplicateCount()).isZero();
    }
}
