package org.asura.schedule.job;

import org.asura.schedule.service.SettlementService;
import org.asura.schedule.service.JobExecutionRecorder;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;

/**
 * 结算任务。
 * <p>
 * {@link DisallowConcurrentExecution} 是这类批处理的生命线：cron 到了但上一轮还没跑完时，
 * Quartz 会把这次触发标记为 BLOCKED 而不重入。没有它，一批数据还没结算完又来一批，
 * 两个线程同时改同一条记录，重试计数和状态都会错。
 * <p>
 * <b>为什么用 setter 注入</b>：Job 实例由 Quartz 创建（不是 Spring 的 bean），Boot 的
 * {@code SpringBeanJobFactory} 只对实例做属性/setter 注入，不会走构造器注入。
 * 也正因为实例由 Quartz 管理，Job 必须无状态：所有状态放数据库或 {@code JobDataMap}，
 * 别在字段里攒东西。
 */
@DisallowConcurrentExecution
public class SettlementJob implements Job {

    private static final Logger log = LoggerFactory.getLogger(SettlementJob.class);

    private SettlementService settlementService;
    private JobExecutionRecorder recorder;

    @Autowired
    public void setSettlementService(SettlementService settlementService) {
        this.settlementService = settlementService;
    }

    @Autowired
    public void setRecorder(JobExecutionRecorder recorder) {
        this.recorder = recorder;
    }

    @Override
    public void execute(JobExecutionContext context) throws JobExecutionException {
        String jobName = context.getJobDetail().getKey().getName();
        Instant startedAt = Instant.now();
        recorder.onStart(jobName);
        SettlementService.BatchResult result = new SettlementService.BatchResult(0, 0, 0);
        String error = null;
        try {
            result = settlementService.processBatch();
            log.info("结算任务执行完成 job={} processed={} succeeded={} failed={} trigger={}",
                    jobName, result.picked(), result.succeeded(), result.failed(),
                    context.getTrigger().getKey().getName());
        } catch (RuntimeException ex) {
            error = ex.getClass().getSimpleName() + ": " + ex.getMessage();
            log.error("结算任务执行失败 job={}", jobName, ex);
            // false：不要立即重跑同一次触发。批处理失败要么等下一个周期，要么人工介入，
            // refireImmediately 会把一次失败放大成连续的密集重试
            throw new JobExecutionException(ex, false);
        } finally {
            recorder.onFinish(jobName, startedAt, result.picked(), result.succeeded(), result.failed(), error);
        }
    }
}