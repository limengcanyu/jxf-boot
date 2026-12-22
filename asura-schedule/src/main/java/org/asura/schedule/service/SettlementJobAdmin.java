package org.asura.schedule.service;

import org.asura.schedule.config.ScheduleProperties;
import org.asura.schedule.job.SettlementJob;
import org.asura.schedule.exception.JobNotRegisteredException;
import org.asura.schedule.exception.JobNotScheduledException;
import org.quartz.CronScheduleBuilder;
import org.quartz.CronTrigger;
import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.JobKey;
import org.quartz.ObjectAlreadyExistsException;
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
import java.util.TimeZone;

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
     * <p>
     * 两个细节都是为了集群滚动重启能起来：
     * <ul>
     *   <li>"checkExists 之后再 addJob"不是原子的，多个实例同时冷启动时后到的那个会拿到
     *       {@link ObjectAlreadyExistsException}，被包成 IllegalStateException 后 ApplicationRunner 直接
     *       把节点启动打挂。这里把它当成"别人已经注册过"，按成功处理；</li>
     *   <li>触发器已存在但 cron 表达式和配置不一致时重排一次。不这么做，改 {@code schedule.settlement.cron}
     *       再重启是不生效的——库里那条旧触发器会一直按老节律跑，只能手工删。</li>
     * </ul>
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
                try {
                    scheduler.addJob(detail, false);
                    log.info("已注册任务 job={}", key);
                } catch (ObjectAlreadyExistsException ex) {
                    log.debug("任务已由其它实例注册 job={}", key);
                }
            }
            if (properties.settlement().autoRegister()) {
                syncCronTrigger(key);
            } else {
                detachCronTrigger();
            }
        } catch (SchedulerException ex) {
            throw new IllegalStateException("注册任务失败", ex);
        }
    }

    /**
     * {@code auto-register=false} 时把库里残留的触发器摘掉。
     * <p>
     * JobStore 是 jdbc 的，触发器会跨重启留在库里。只跳过"挂触发器"这一步的话，
     * 运维把开关改成 false 想让自动调度停下，重启后那条旧 cron 仍在跑，
     * 日志却写着"不挂 cron（手动触发模式）"——配置与实际相反，是最难查的那种错。
     */
    private void detachCronTrigger() throws SchedulerException {
        TriggerKey tKey = triggerKey();
        if (scheduler.checkExists(tKey)) {
            scheduler.unscheduleJob(tKey);
            log.warn("auto-register=false，已移除库中残留的 cron 触发器 {}", tKey);
        }
    }

    /**
     * 让库里的 cron 触发器与配置对齐：没有就挂，有但表达式不同就重排，一致则不动。
     */
    private void syncCronTrigger(JobKey key) throws SchedulerException {
        String cron = properties.settlement().cron();
        TriggerKey tKey = triggerKey();
        if (!scheduler.checkExists(tKey)) {
            schedule(key, cron);
            return;
        }
        Trigger existing = scheduler.getTrigger(tKey);
        if (existing instanceof CronTrigger cronTrigger && !cron.equals(cronTrigger.getCronExpression())) {
            scheduler.rescheduleJob(tKey, newTrigger(key, cron));
            log.info("cron 变更，已重排触发器 {} -> {}", cronTrigger.getCronExpression(), cron);
        }
    }

    private void schedule(JobKey key, String cron) throws SchedulerException {
        try {
            CronTrigger trigger = newTrigger(key, cron);
            scheduler.scheduleJob(trigger);
            log.info("已挂载 cron 触发器 cron={} 下次触发={}", cron, trigger.getNextFireTime());
        } catch (ObjectAlreadyExistsException ex) {
            log.debug("触发器已由其它实例挂载 key={}", triggerKey());
        }
    }

    /**
     * 触发器必须显式带时区。
     * <p>
     * {@code CronScheduleBuilder.cronSchedule(...)} 不传时区时用的是 JVM 默认时区，
     * 而容器镜像默认 UTC：同一份 {@code cron: 0 0 3 * * ?}，在开发机（+8）是凌晨 3 点，
     * 换到 UTC 容器就变成北京时间上午 11 点。这个偏差不会报错、接口也看不出异常，
     * 只有对业务时间敏感的人才会发现——所以时区从配置读，并在 {@link ScheduleProperties} 里校验。
     */
    private CronTrigger newTrigger(JobKey key, String cron) {
        return TriggerBuilder.newTrigger()
                .withIdentity(triggerKey())
                .forJob(key)
                .withSchedule(CronScheduleBuilder.cronSchedule(cron)
                        .inTimeZone(TimeZone.getTimeZone(properties.settlement().zone()))
                        .withMisfireHandlingInstructionDoNothing())
                .build();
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
            requireTriggerForAdmin();
            scheduler.pauseTrigger(triggerKey());
            log.info("已暂停任务 {}", jobKey().getName());
        } catch (SchedulerException ex) {
            throw new IllegalStateException("暂停任务失败", ex);
        }
    }

    public void resume() {
        try {
            requireTriggerForAdmin();
            scheduler.resumeTrigger(triggerKey());
            log.info("已恢复任务 {}", jobKey().getName());
        } catch (SchedulerException ex) {
            throw new IllegalStateException("恢复任务失败", ex);
        }
    }

    /**
     * 暂停/恢复只对 cron 触发器有意义，但"没触发器"有两种完全不同的原因，不能都报 404：
     * 任务本身不存在（真丢了，去补注册），或任务在、只是没挂触发器（auto-register=false / 触发器被删，
     * 改了配置或手工 re-register 就好）。混成一个 404 会把运维往错误的方向引。
     */
    private void requireTriggerForAdmin() throws SchedulerException {
        if (scheduler.checkExists(triggerKey())) {
            return;
        }
        String jobName = jobKey().getName();
        if (scheduler.checkExists(jobKey())) {
            throw new JobNotScheduledException(jobName);
        }
        throw new JobNotRegisteredException(jobName);
    }

    /**
     * 查任务状态。{@code nextFireTime} 为 null 说明没挂触发器、已暂停，或已跑完（不再自动触发）。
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
            Date previous = trigger == null ? null : trigger.getPreviousFireTime();
            return new JobStatus(
                    key.getName(),
                    properties.settlement().cron(),
                    state.name(),
                    nextFireTimeOf(state, trigger),
                    toInstant(previous),
                    recorder.recent(key.getName()));
        } catch (SchedulerException ex) {
            throw new IllegalStateException("查询任务状态失败", ex);
        }
    }

    /**
     * "下次触发时间"只在任务真会再被触发时才给。
     * <p>
     * {@code pauseTrigger} 之后 Quartz 并不会把 {@code CronTrigger} 的 {@code nextFireTime} 清掉，
     * 它还留着暂停那一刻算出来的计划时刻。照抄出去的后果是：任务已经暂停了，接口仍报
     * {@code nextFireTime=11:12:20}，而查的时候已经是 11:12:29——运维看到的是一个过去的时刻，
     * 只会判断"任务卡住了/漏跑了"，再去手工补跑，而真因是"有人按了暂停"。
     * <p>
     * {@code BLOCKED}（上一轮还没跑完，本轮被 {@code @DisallowConcurrentExecution} 挡住）例外：
     * 这个状态是暂时的，下一轮仍会触发，保留时间才有意义。
     */
    private static Instant nextFireTimeOf(Trigger.TriggerState state, Trigger trigger) {
        if (trigger == null) {
            return null;
        }
        boolean willFireAgain = state == Trigger.TriggerState.NORMAL || state == Trigger.TriggerState.BLOCKED;
        return willFireAgain ? toInstant(trigger.getNextFireTime()) : null;
    }

    private static Instant toInstant(Date date) {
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