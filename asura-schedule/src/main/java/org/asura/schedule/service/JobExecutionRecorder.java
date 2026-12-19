package org.asura.schedule.service;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 最近若干次任务执行的记录。
 * <p>
 * 生产上这些数据应该进指标与告警；这里保留内存版本，是为了让"任务到底跑没跑、跑了多久、成没成"
 * 成为可断言的事实，而不是靠翻日志猜。
 * <p>
 * {@code maxConcurrent(jobName)} 是给并发保护用的哨兵：{@code @DisallowConcurrentExecution} 若被误删，
 * 这个数会变成 2，测试立刻红。计数按 jobName 分开，不混在一起算。
 */
@Component
public class JobExecutionRecorder {

    private static final int MAX_KEEP = 50;

    private final Map<String, Deque<JobExecution>> executions = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> running = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> maxRunning = new ConcurrentHashMap<>();

    public void onStart(String jobName) {
        int current = running.computeIfAbsent(jobName, key -> new AtomicInteger()).incrementAndGet();
        maxRunning.computeIfAbsent(jobName, key -> new AtomicInteger()).accumulateAndGet(current, Math::max);
    }

    public void onFinish(String jobName, Instant startedAt, int processed, String error) {
        // 收敛到 0：配对漏了 onStart 时（例如 onStart 之前就抛了）计数会掉到负数，
        // 这个负数还会被 clear() 当成"并发峰值"存下来，maxConcurrent 从此永久是 -1
        running.computeIfAbsent(jobName, key -> new AtomicInteger())
                .updateAndGet(current -> Math.max(0, current - 1));
        Deque<JobExecution> deque = executions.computeIfAbsent(jobName, key -> new ArrayDeque<>());
        synchronized (deque) {
            deque.addFirst(new JobExecution(jobName, startedAt, Duration.between(startedAt, Instant.now()).toMillis(),
                    processed, error, Thread.currentThread().getName()));
            while (deque.size() > MAX_KEEP) {
                deque.removeLast();
            }
        }
    }

    public List<JobExecution> recent(String jobName) {
        Deque<JobExecution> deque = executions.get(jobName);
        if (deque == null) {
            return List.of();
        }
        synchronized (deque) {
            return List.copyOf(deque);
        }
    }

    /**
     * 某个 JobKey 曾经达到的最大并发数，正常情况下恒为 1。
     * <p>
     * 按 jobName 分开统计：全局一个计数器时，两个不同任务各跑一次就会变成 2，
     * 把"这个任务被重入了"的告警变成误报，哨兵也就没意义了。
     */
    public int maxConcurrent(String jobName) {
        AtomicInteger max = maxRunning.get(jobName);
        return max == null ? 0 : max.get();
    }

    /** 清空历史记录（测试用）。{@code running} 不重置：尚有任务在跑时，增删必须配平 */
    public void clear() {
        executions.clear();
        maxRunning.clear();
        running.forEach((jobName, current) -> maxRunning.put(jobName, new AtomicInteger(current.get())));
    }

    /**
     * 一次执行的结果。
     *
     * @param processed 本轮处理的条数
     * @param error     异常摘要，正常结束为 null
     */
    public record JobExecution(String jobName,
                               Instant startedAt,
                               long costMillis,
                               int processed,
                               String error,
                               String workerThread) {
    }
}