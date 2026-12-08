package org.asura.schedule.support;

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
 * {@code concurrent} 计数器是给并发保护用的：{@code @DisallowConcurrentExecution} 若被误删，
 * 这个数会变成 2，测试立刻红。
 */
@Component
public class JobExecutionRecorder {

    private static final int MAX_KEEP = 50;

    private final Map<String, Deque<JobExecution>> executions = new ConcurrentHashMap<>();
    private final AtomicInteger running = new AtomicInteger();
    private final AtomicInteger maxRunning = new AtomicInteger();

    public void onStart() {
        int current = running.incrementAndGet();
        maxRunning.accumulateAndGet(current, Math::max);
    }

    public void onFinish(String jobName, Instant startedAt, int processed, String error) {
        running.decrementAndGet();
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

    /** 同一 JobKey 曾经达到的最大并发数，正常情况下恒为 1 */
    public int maxConcurrent() {
        return maxRunning.get();
    }

    /** 清空历史记录（测试用）。{@code running} 不重置：尚有任务在跑时，增删必须配平 */
    public void clear() {
        executions.clear();
        maxRunning.set(running.get());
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