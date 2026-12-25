package org.asura.rocketmq.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.asura.rocketmq.domain.ParcelTimeline;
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

    private static ParcelTrace trace(String waybillNo, int sequence, TraceStatus status) {
        return new ParcelTrace(waybillNo, sequence, status, "南阳", 1_700_000_000_000L + sequence);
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
        // 乱序不是重复：README 写的是"四类结果互斥"，混在一个计数里就没法判断上游到底在重投还是乱序
        assertThat(projection.skippedDuplicateCount()).isZero();
    }

    /**
     * 四个计数必须互斥，各自只记自己那一类。
     *
     * <p>原来 {@code skippedDuplicates} 是个"兜底计数"：乱序、终态拒绝都会往里加一次。
     * 于是 {@code GET /api/stats} 上"重复 3 条"既可能是上游在重投，也可能是队列映射出了错、
     * 还可能是签收后上游状态机倒退——三种完全不同的故障被压成一个数，读数的人只能猜。
     */
    @Test
    @DisplayName("重复 / 乱序 / 终态拒绝各记各的，互不叠加")
    void countersAreMutuallyExclusive() {
        projection.apply(trace("WB-1", 1, TraceStatus.PICKED_UP));
        projection.apply(trace("WB-1", 2, TraceStatus.DELIVERED));

        assertThat(projection.apply(trace("WB-1", 2, TraceStatus.DELIVERED))).isFalse();  // 重复
        assertThat(projection.apply(trace("WB-1", 1, TraceStatus.IN_TRANSIT))).isFalse(); // 乱序
        assertThat(projection.apply(trace("WB-1", 3, TraceStatus.IN_TRANSIT))).isFalse(); // 终态拒绝

        assertThat(projection.skippedDuplicateCount()).isEqualTo(1);
        assertThat(projection.skippedOutOfOrderCount()).isEqualTo(1);
        assertThat(projection.rejectedAfterTerminalCount()).isEqualTo(1);
        assertThat(projection.acceptedCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("不同运单互不干扰，各管各的序号")
    void shouldKeepWaybillsIndependent() {
        projection.apply(trace("WB-1", 1));
        projection.apply(trace("WB-2", 1));

        assertThat(projection.all()).hasSize(2);
        // 顺序必须按运单号定，不能跟着 HashMap 的哈希顺序走：
        // /api/parcels 的输出要稳定，否则同一个查询两次刷新顺序不同，前端分页和人工比对都会错
        assertThat(projection.all()).extracting(ParcelTimeline::waybillNo)
                .containsExactly("WB-1", "WB-2");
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

    /**
     * 排序不能是"碰巧对"。
     *
     * <p>"WB-1" 与 "a" 的字典序是 WB-1 在前，但它们在 HashMap 里的桶号分别是 7 和 1——
     * 迭代顺序正好反着。用一对哈希顺序与字典序相反的运单号，
     * sorted(...) 被去掉（comparator 恒返 0）时顺序立刻变，测试才会红。</p>
     */
    @Test
    @DisplayName("all() 按运单号字典序排，与 HashMap 的桶顺序无关")
    void allIsSortedByWaybillNoNotHashOrder() {
        projection.apply(trace("WB-1", 1));
        projection.apply(trace("a", 1));

        assertThat(projection.all()).extracting(ParcelTimeline::waybillNo)
                .containsExactly("WB-1", "a");
    }

    @Test
    @DisplayName("clear 把时间线与计数一起重置")
    void shouldResetOnClear() {
        projection.apply(trace("WB-1", 2));
        projection.apply(trace("WB-1", 2));
        // 顺带造一条乱序（序号 1 比已有的 2 小）：四个计数都非 0，才看得出 clear 有没有漏清某一项
        projection.apply(trace("WB-1", 1));

        projection.clear();

        assertThat(projection.find("WB-1")).isEmpty();
        assertThat(projection.acceptedCount()).isZero();
        assertThat(projection.skippedDuplicateCount()).isZero();
        assertThat(projection.skippedOutOfOrderCount()).isZero();
        assertThat(projection.rejectedAfterTerminalCount()).isZero();
    }

    /**
     * 签收之后再上报的轨迹必须丢掉。
     *
     * <p>不拦的表现是 {@code latestStatus} 从 DELIVERED 被后来的 IN_TRANSIT 覆盖回去——
     * 面单状态倒退，客服看到的"已签收"又变回"运输中"，而 {@code ParcelTrace#isTerminal()}
     * 与 README 里那句"签收后不应再有新轨迹"都成了一句没人执行的约定。</p>
     */
    @Test
    @DisplayName("已签收的时间线不再接受新轨迹，计入 rejectedAfterTerminal")
    void shouldRejectTraceAfterTerminal() {
        projection.apply(trace("WB-1", 1, TraceStatus.PICKED_UP));
        projection.apply(trace("WB-1", 2, TraceStatus.DELIVERED));

        assertThat(projection.apply(trace("WB-1", 3, TraceStatus.IN_TRANSIT))).isFalse();

        assertThat(projection.find("WB-1").orElseThrow().latestStatus()).isEqualTo(TraceStatus.DELIVERED);
        assertThat(projection.find("WB-1").orElseThrow().size()).isEqualTo(2);
        assertThat(projection.rejectedAfterTerminalCount()).isEqualTo(1);
        // 终态拒绝既不是重复也不是乱序，两个计数都不能跟着涨
        assertThat(projection.skippedDuplicateCount()).isZero();
        // 终态拒绝不算乱序：两者要分开计数，否则"上游状态机在倒退"和"生产端乱序"混成一个数
        assertThat(projection.skippedOutOfOrderCount()).isZero();
    }

    @Test
    @DisplayName("终态之后同序号的重复仍只算重复，不重复计入终态拒绝")
    void duplicateAfterTerminalCountsAsDuplicateOnly() {
        projection.apply(trace("WB-1", 1, TraceStatus.DELIVERED));

        assertThat(projection.apply(trace("WB-1", 1, TraceStatus.DELIVERED))).isFalse();

        assertThat(projection.skippedDuplicateCount()).isEqualTo(1);
        assertThat(projection.rejectedAfterTerminalCount()).isZero();
    }

    @Test
    @DisplayName("clear 同时重置终态拒绝计数")
    void shouldResetTerminalRejectionOnClear() {
        projection.apply(trace("WB-1", 1, TraceStatus.DELIVERED));
        projection.apply(trace("WB-1", 2, TraceStatus.IN_TRANSIT));

        projection.clear();

        assertThat(projection.rejectedAfterTerminalCount()).isZero();
    }
}
