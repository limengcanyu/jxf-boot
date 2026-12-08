package org.asura.schedule.service;

import org.asura.schedule.config.ScheduleProperties;
import org.asura.schedule.job.SettlementJob;
import org.asura.schedule.service.exception.JobNotRegisteredException;
import org.asura.schedule.support.JobExecutionRecorder;
import org.quartz.CronScheduleBuilder;
import org.quartz.CronTrigger;
import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;
import org.quartz.TriggerKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Date;
import java.util.List;

/**
 * 任务管理：注册、暂停、恢复、立即执行、删除、查状态。
 * <p>
 * 关键设计：
 * <ul>
 *   <li>JobDetail 用 {@code storeDurably()}，没有触发器也留在库里——这样"暂停/删触发器但保留任务定义"是可能的；</li>
 *   <li>注册是<b>幂等</b>的（先 {@code checkExists}），重启后不会产生重复触发器；</li>
 *   <li>misfire 策略显式写 {@code DoNothing}：错过就跳过，不补跑。批处理补跑往往比漏跑更危险
 *       （补跑会一次性涌入大量数据，把下游打挂），要补请人工触发。</li>
 * </ul>
 */
@Service
public class SettlementJobAdmin {

    private static final Logger log = LoggerFactory.getLogger(SettlementJobAdmin.class);

    private static final String GROUP = "asura";

    private final Scheduler scheduler;
    private final ScheduleProperties properties;
    private final JobExecutionRecorder recorder;

    public SettlementJobAdmin(Scheduler scheduler, ScheduleProperties properties, JobExecutionRecorder recorder) {
        this.scheduler = scheduler;
        this.properties = properties;
        this.recorder = recorder;
    }

    public JobKey jobKey() {
        return JobKey.jobKey(properties.settlement().jobName(), GROUP);
    }

    /**
     * 校验路径里的 jobName 就是本模块注册的任务。
     * <p>
     * 不做任意 jobName 透传：调度器里可能有其它组件注册的任务，接口只该管自己这一份。
     */
    public JobStatus require(String jobName) {
        if (!jobKey().getName().equals(jobName)) {
            throw new JobNotRegisteredException(jobName);
        }
        return status();
    }

    private TriggerKey triggerKey() {
        return TriggerKey.triggerKey(properties.settlement().jobName() + "Trigger", GROUP);
    }

    /**
     * 幂等注册：JobDetail 一定存在；cron 触发器由 {@code autoRegister} 决定挂不挂。
     */
    public void ensureRegistered() {
        try {
            JobKey key = jobKey();
            if (!scheduler.checkExists(key)) {
                JobDetail detail = JobBuilder.newJob(SettlementJob.class)
                        .withIdentity(key)
                        .withDescription("结算批处理")
                        .storeDurably()
                        .build();
                scheduler.addJob(detail, false);
                log.info("已注册任务 job={}", key);
            }
            if (properties.settlement().autoRegister() && !scheduler.checkExists(triggerKey())) {
                CronTrigger trigger = TriggerBuilder.newTrigger()
                        .withIdentity(triggerKey())
                        .forJob(key)
                        .withSchedule(CronScheduleBuilder.cronSchedule(properties.settlement().cron())
                                .withMisfireHandlingInstructionDoNothing())
                        .build();
                scheduler.scheduleJob(trigger);
                log.info("已挂载 cron 触发器 cron={} 下次触发={}", properties.settlement().cron(), trigger.getNextFireTime());
            }
        } catch (SchedulerException ex) {
            throw new IllegalStateException("注册任务失败", ex);
        }
    }

    /** 立即执行一次（不影响 cron）。运维排障最常用的动作。 */
    public void runOnce() {
        try {
            JobKey key = jobKey();
            if (!scheduler.checkExists(key)) {
                throw new JobNotRegisteredException(key.getName());
            }
            scheduler.triggerJob(key);
            log.info("手动触发任务 job={}", key);
        } catch (SchedulerException ex) {
            throw new IllegalStateException("触发任务失败", ex);
        }
    }

    public void pause() {
        try {
            if (!scheduler.checkExists(triggerKey())) {
                throw new JobNotRegisteredException(jobKey().getName());
            }
            scheduler.pauseTrigger(triggerKey());
            log.info("已暂停任务 {}", jobKey().getName());
        } catch (SchedulerException ex) {
            throw new IllegalStateException("暂停任务失败", ex);
        }
    }

    public void resume() {
        try {
            if (!scheduler.checkExists(triggerKey())) {
                throw new JobNotRegisteredException(jobKey().getName());
            }
            scheduler.resumeTrigger(triggerKey());
            log.info("已恢复任务 {}", jobKey().getName());
        } catch (SchedulerException ex) {
            throw new IllegalStateException("恢复任务失败", ex);
        }
    }

    /**
     * 查任务状态。{@code nextFireTime} 为 null 说明没挂触发器（或已暂停到期）。
     */
    public JobStatus status() {
        JobKey key = jobKey();
        try {
            if (!scheduler.checkExists(key)) {
                throw new JobNotRegisteredException(key.getName());
            }
            TriggerKey tKey = triggerKey();
            boolean triggerExists = scheduler.checkExists(tKey);
            Trigger.TriggerState state = triggerExists
                    ? scheduler.getTriggerState(tKey)
                    : Trigger.TriggerState.NONE;
            // Scheduler 没有按 TriggerKey 取时间的方法，要先拿 Trigger 再从它身上读
            Trigger trigger = triggerExists ? scheduler.getTrigger(tKey) : null;
            Date next = trigger == null ? null : trigger.getNextFireTime();
            Date previous = trigger == null ? null : trigger.getPreviousFireTime();
            return new JobStatus(
                    key.getName(),
                    properties.settlement().cron(),
                    state.name(),
                    toInstant(next),
                    toInstant(previous),
                    recorder.recent(key.getName()));
        } catch (SchedulerException ex) {
            throw new IllegalStateException("查询任务状态失败", ex);
        }
    }

    private Instant toInstant(Date date) {
        return date == null ? null : date.toInstant();
    }

    /**
     * 任务状态。{@code recentExecutions} 按时间倒序，第一个是最近一次。
     */
    public record JobStatus(String jobName,
                            String cron,
                            String triggerState,
                            Instant nextFireTime,
                            Instant previousFireTime,
                            List<JobExecutionRecorder.JobExecution> recentExecutions) {
    }
}