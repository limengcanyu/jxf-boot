package org.asura.batch.web.dto;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.step.StepExecution;

/**
 * 一次 job 执行的快照。
 *
 * <p>读写跳过三个计数是**所有 step 累加**的结果：chunk 模式下 read/write 按 item 计，
 * 与"处理了多少条业务数据"对齐；失败原因只取 {@code Throwable} 的类型和消息，
 * 不把整个堆栈塞进响应体。
 *
 * <p>这份快照必须能回答三个问题，否则调用方只能去翻日志：
 * <ol>
 *   <li><b>为什么失败</b>：job 级与 step 级都要取（只用 {@code getFailureExceptions()} 不够）。
 *       后者只有 job 级的异常；chunk 里跳过数超限（{@code SkipLimitExceededException}）、
 *       tasklet 抛 {@code IllegalStateException} 都记在 <b>step</b> 级，实测 6 行全脏的导入
 *       返回 {@code status=FAILED}、{@code skipCount=5}、{@code failures=[]}——原因一个字都没有。</li>
 *   <li><b>跑出了什么</b>：{@code jobContext} 暴露 job 级 {@code ExecutionContext}。
 *       {@code numberPipelineJob} 把 {@code total} 从 step 提升到 job 级（{@code ExecutionContextPromotionListener}），
 *       但接口不吐出来的话，这个 listener 白做：tasklet 模式 read/write/skip 全是 0，
 *       响应里没有一个数字能说明结果，只能去读 {@code summary.txt}。</li>
 *   <li><b>什么时候跑的</b>：时间戳带时区。Batch 内部存的是 {@code LocalDateTime}，
 *       直接序列化成 {@code 2026-12-23T07:43:52.880448}，客户端按自己时区解析，
 *       运维在 UTC 容器里看到的和本地看到的会差 8 小时。</li>
 * </ol>
 */
public record JobExecutionResponse(
        long executionId,
        String jobName,
        String runId,
        String status,
        String exitCode,
        OffsetDateTime startTime,
        OffsetDateTime endTime,
        long readCount,
        long writeCount,
        long skipCount,
        List<String> failures,
        Map<String, Object> jobContext) {

    public static JobExecutionResponse from(JobExecution execution) {
        long read = 0;
        long write = 0;
        long skip = 0;
        for (StepExecution stepExecution : execution.getStepExecutions()) {
            read += stepExecution.getReadCount();
            write += stepExecution.getWriteCount();
            skip += stepExecution.getSkipCount();
        }

        return new JobExecutionResponse(
                execution.getId(),
                execution.getJobInstance().getJobName(),
                execution.getJobParameters().getString("runId"),
                execution.getStatus().name(),
                execution.getExitStatus().getExitCode(),
                toOffset(execution.getStartTime()),
                toOffset(execution.getEndTime()),
                read,
                write,
                skip,
                failuresOf(execution),
                visibleContextOf(execution));
    }

    /**
     * job 级 + 所有 step 级的失败原因，job 级在前、按异常实例去重。
     *
     * <p>不用 {@code getAllFailureExceptions()}：它只是把两边拼起来，顺序取决于框架版本——
     * Spring Batch 6 里 step 级排在 job 级之前，4.x 相反。顺序是接口契约的一部分
     * （"根因在前"），由我们自己按 job → step 拼，不跟着框架实现走。
     */
    private static List<String> failuresOf(JobExecution execution) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        List<String> failures = new ArrayList<>();
        collect(failures, seen, execution.getFailureExceptions());
        for (StepExecution stepExecution : execution.getStepExecutions()) {
            collect(failures, seen, stepExecution.getFailureExceptions());
        }
        return List.copyOf(failures);
    }

    /**
     * 收集一组失败原因。
     *
     * <p>包内可见是为了能直接喂三种"框架给不出来"的输入：集合为 {@code null}（自定义
     * {@code JobExecution} 实现可能这么干）、集合里带 {@code null} 元素、同一个异常实例重复出现。</p>
     */
    static void collect(List<String> target, Set<Throwable> seen, Collection<Throwable> throwables) {
        if (throwables == null) {
            return;
        }
        for (Throwable throwable : throwables) {
            // 同一个异常对象可能同时挂在 job 和 step 上，去重按实例而不是按文案：
            // 两行脏数据产生两条消息完全相同的跳过异常是正常的，按文案去重会把它们吞掉
            if (throwable != null && seen.add(throwable)) {
                target.add(describe(throwable));
            }
        }
    }

    private static String describe(Throwable throwable) {
        String message = throwable.getMessage();
        // 有些异常（如 NullPointerException）没有 message，拼成 "X: null" 会让人以为消息丢了
        return throwable.getClass().getSimpleName()
                + ": " + (message == null || message.isBlank() ? "(无消息)" : message);
    }

    /**
     * job 级上下文里真正是"结果"的键。
     *
     * <p>{@code batch.version} 是框架自己写进去的元数据，对调用方没有意义，滤掉；
     * 业务键（{@code total}、{@code numberCount}、{@code deletedCount}）原样返回，
     * 数值类型（Integer/Long）由 Jackson 直接序列化成 JSON 数字。
     */
    private static Map<String, Object> visibleContextOf(JobExecution execution) {
        Map<String, Object> visible = new LinkedHashMap<>();
        execution.getExecutionContext().toMap().forEach((key, value) -> {
            if (isVisibleContextKey(key)) {
                visible.put(key, value);
            }
        });
        return Collections.unmodifiableMap(visible);
    }

    /**
     * 这个 job 级上下文的键要不要吐给调用方。
     *
     * <p>两件都要挡：{@code batch.*} 是框架写的版本元数据，对调用方没有意义；
     * 键为 {@code null} 说明上游塞了非字符串键，拼 {@code startsWith} 会直接 NPE，
     * 一个快照接口不该因此 500。</p>
     */
    static boolean isVisibleContextKey(Object key) {
        // 非 String 键（null 或上游塞错了类型）一律不吐：拼前缀会 NPE 或 ClassCastException，
        // 一个只读快照接口不该因此 500
        return key instanceof String name && !name.startsWith("batch.");
    }

    private static OffsetDateTime toOffset(LocalDateTime time) {
        return time == null ? null : time.atZone(ZoneId.systemDefault()).toOffsetDateTime();
    }
}