package org.asura.schedule.service;

import org.asura.schedule.config.ScheduleProperties;
import org.asura.schedule.exception.JobNotRegisteredException;
import org.asura.schedule.exception.JobNotScheduledException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.quartz.CronTrigger;
import org.quartz.JobKey;
import org.quartz.ObjectAlreadyExistsException;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.Trigger;
import org.quartz.TriggerKey;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.time.Instant;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 任务管理：幂等注册、手动触发、暂停/恢复、状态查询，以及 Scheduler 抛异常时的翻译。
 * <p>
 * 全部 mock Scheduler：这些分支（任务不存在、触发器不存在、调度器异常）在真库 IT 里很难稳定构造。
 */
class SettlementJobAdminTest {

    private Scheduler scheduler;
    private JobExecutionRecorder recorder;
    private SettlementJobAdmin admin;

    @BeforeEach
    void setUp() {
        scheduler = mock(Scheduler.class);
        recorder = new JobExecutionRecorder();
        admin = new SettlementJobAdmin(scheduler, properties(true), recorder);
    }

    @Test
    @DisplayName("jobKey 固定为 settlementJob/asura")
    void jobKeyUsesConfiguredName() {
        assertThat(admin.jobKey()).isEqualTo(JobKey.jobKey("settlementJob", "asura"));
    }

    @Test
    @DisplayName("require 只放行本模块注册的任务名")
    void requireRejectsForeignJobName() throws SchedulerException {
        when(scheduler.checkExists(any(JobKey.class))).thenReturn(true);
        when(scheduler.checkExists(any(TriggerKey.class))).thenReturn(false);

        assertThat(admin.require("settlementJob").jobName()).isEqualTo("settlementJob");
        assertThatThrownBy(() -> admin.require("otherJob"))
                .isInstanceOf(JobNotRegisteredException.class)
                .hasMessageContaining("otherJob");
    }

    @Test
    @DisplayName("首次注册：任务与 cron 触发器都写进 JobStore")
    void ensureRegisteredCreatesJobAndTrigger() throws SchedulerException {
        when(scheduler.checkExists(any(JobKey.class))).thenReturn(false);
        when(scheduler.checkExists(any(TriggerKey.class))).thenReturn(false);

        admin.ensureRegistered();

        verify(scheduler).addJob(any(), any(Boolean.class));
        verify(scheduler).scheduleJob(any(Trigger.class));
    }

    @Test
    @DisplayName("重复注册幂等：已存在就不再 addJob / scheduleJob")
    void ensureRegisteredIsIdempotent() throws SchedulerException {
        when(scheduler.checkExists(any(JobKey.class))).thenReturn(true);
        when(scheduler.checkExists(any(TriggerKey.class))).thenReturn(true);

        admin.ensureRegistered();

        verify(scheduler, never()).addJob(any(), any(Boolean.class));
        verify(scheduler, never()).scheduleJob(any(Trigger.class));
    }

    @Test
    @DisplayName("autoRegister=false：只留任务定义，不挂触发器")
    void autoRegisterFalseSkipsTrigger() throws SchedulerException {
        admin = new SettlementJobAdmin(scheduler, properties(false), recorder);
        when(scheduler.checkExists(any(JobKey.class))).thenReturn(false);
        when(scheduler.checkExists(any(TriggerKey.class))).thenReturn(false);

        admin.ensureRegistered();

        verify(scheduler).addJob(any(), any(Boolean.class));
        verify(scheduler, never()).scheduleJob(any(Trigger.class));
    }

    @Test
    @DisplayName("Scheduler 异常翻译成 IllegalStateException，不把 checked 异常抛给调用方")
    void schedulerFailureWrapped() throws SchedulerException {
        when(scheduler.checkExists(any(JobKey.class))).thenThrow(new SchedulerException("db down"));

        assertThatThrownBy(() -> admin.ensureRegistered())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("注册任务失败")
                .hasCauseInstanceOf(SchedulerException.class);
    }

    @Test
    @DisplayName("runOnce：任务存在才触发，否则 404")
    void runOnceChecksExistence() throws SchedulerException {
        when(scheduler.checkExists(any(JobKey.class))).thenReturn(true);
        admin.runOnce();
        verify(scheduler).triggerJob(admin.jobKey());

        when(scheduler.checkExists(any(JobKey.class))).thenReturn(false);
        assertThatThrownBy(() -> admin.runOnce()).isInstanceOf(JobNotRegisteredException.class);
    }

    @Test
    @DisplayName("runOnce 的调度器异常同样翻译")
    void runOnceFailureWrapped() throws SchedulerException {
        when(scheduler.checkExists(any(JobKey.class))).thenReturn(true);
        org.mockito.Mockito.doThrow(new SchedulerException("x")).when(scheduler).triggerJob(any(JobKey.class));

        assertThatThrownBy(() -> admin.runOnce())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("触发任务失败");
    }

    @Test
    @DisplayName("pause / resume 作用于触发器；触发器不存在时 404")
    void pauseAndResumeRequireTrigger() throws SchedulerException {
        when(scheduler.checkExists(any(TriggerKey.class))).thenReturn(true);

        admin.pause();
        admin.resume();

        verify(scheduler).pauseTrigger(any(TriggerKey.class));
        verify(scheduler).resumeTrigger(any(TriggerKey.class));

        when(scheduler.checkExists(any(TriggerKey.class))).thenReturn(false);
        assertThatThrownBy(() -> admin.pause()).isInstanceOf(JobNotRegisteredException.class);
        assertThatThrownBy(() -> admin.resume()).isInstanceOf(JobNotRegisteredException.class);
    }

    @Test
    @DisplayName("pause / resume 的调度器异常翻译")
    void pauseResumeFailureWrapped() throws SchedulerException {
        when(scheduler.checkExists(any(TriggerKey.class))).thenReturn(true);
        org.mockito.Mockito.doThrow(new SchedulerException("x")).when(scheduler).pauseTrigger(any(TriggerKey.class));
        org.mockito.Mockito.doThrow(new SchedulerException("x")).when(scheduler).resumeTrigger(any(TriggerKey.class));

        assertThatThrownBy(() -> admin.pause()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("暂停任务失败");
        assertThatThrownBy(() -> admin.resume()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("恢复任务失败");
    }

    @Test
    @DisplayName("状态查询：运行时给出 TriggerState 与上下次触发时间")
    void statusWithTrigger() throws SchedulerException {
        Trigger trigger = mock(Trigger.class);
        Date next = Date.from(Instant.parse("2026-01-01T00:00:00Z"));
        Date previous = Date.from(Instant.parse("2025-12-31T23:59:00Z"));
        when(trigger.getNextFireTime()).thenReturn(next);
        when(trigger.getPreviousFireTime()).thenReturn(previous);
        when(scheduler.checkExists(any(JobKey.class))).thenReturn(true);
        when(scheduler.checkExists(any(TriggerKey.class))).thenReturn(true);
        when(scheduler.getTriggerState(any(TriggerKey.class))).thenReturn(Trigger.TriggerState.NORMAL);
        when(scheduler.getTrigger(any(TriggerKey.class))).thenReturn(trigger);

        SettlementJobAdmin.JobStatus status = admin.status();

        assertThat(status.triggerState()).isEqualTo("NORMAL");
        assertThat(status.nextFireTime()).isEqualTo(next.toInstant());
        assertThat(status.previousFireTime()).isEqualTo(previous.toInstant());
        assertThat(status.recentExecutions()).isEmpty();
    }

    /**
     * Quartz 暂停触发器后不会把 {@link Trigger#getNextFireTime()} 清空：它仍留着暂停那一刻算出的计划时刻，
     * 而这个时刻往往已经过去了。原样透出时，运维看到 PAUSED + 一个过去的下次触发时间，会判断"任务卡住了"
     * 而跑去手工补跑——真因是有人按了暂停。暂停态必须报 null。
     */
    @Test
    @DisplayName("状态查询：暂停后不再声称有下次触发时间，上次触发时间仍保留")
    void pausedTriggerHasNoNextFireTime() throws SchedulerException {
        Trigger trigger = mock(Trigger.class);
        Date staleNext = Date.from(Instant.parse("2026-01-01T00:00:00Z"));
        Date previous = Date.from(Instant.parse("2025-12-31T23:59:00Z"));
        when(trigger.getNextFireTime()).thenReturn(staleNext);
        when(trigger.getPreviousFireTime()).thenReturn(previous);
        when(scheduler.checkExists(any(JobKey.class))).thenReturn(true);
        when(scheduler.checkExists(any(TriggerKey.class))).thenReturn(true);
        when(scheduler.getTriggerState(any(TriggerKey.class))).thenReturn(Trigger.TriggerState.PAUSED);
        when(scheduler.getTrigger(any(TriggerKey.class))).thenReturn(trigger);

        SettlementJobAdmin.JobStatus status = admin.status();

        assertThat(status.nextFireTime()).isNull();
        assertThat(status.previousFireTime()).isEqualTo(previous.toInstant());
    }

    /**
     * BLOCKED 是"上一轮还在跑，这一轮被 {@code @DisallowConcurrentExecution} 挡住"，
     * 属于暂时状态，下一轮照旧触发，所以下次触发时间必须保留——否则阻塞期间监控会以为任务停了。
     */
    @Test
    @DisplayName("状态查询：BLOCKED 仍保留下次触发时间（只是暂时挡住）")
    void blockedTriggerKeepsNextFireTime() throws SchedulerException {
        Trigger trigger = mock(Trigger.class);
        Date next = Date.from(Instant.parse("2026-01-01T00:00:00Z"));
        when(trigger.getNextFireTime()).thenReturn(next);
        when(scheduler.checkExists(any(JobKey.class))).thenReturn(true);
        when(scheduler.checkExists(any(TriggerKey.class))).thenReturn(true);
        when(scheduler.getTriggerState(any(TriggerKey.class))).thenReturn(Trigger.TriggerState.BLOCKED);
        when(scheduler.getTrigger(any(TriggerKey.class))).thenReturn(trigger);

        assertThat(admin.status().nextFireTime()).isEqualTo(next.toInstant());
    }

    @ParameterizedTest
    @EnumSource(value = Trigger.TriggerState.class, names = {"COMPLETE", "ERROR"})
    @DisplayName("状态查询：跑完或出错的触发器同样不该给出下次触发时间")
    void finishedTriggerHasNoNextFireTime(Trigger.TriggerState state) throws SchedulerException {
        Trigger trigger = mock(Trigger.class);
        when(trigger.getNextFireTime()).thenReturn(Date.from(Instant.parse("2026-01-01T00:00:00Z")));
        when(scheduler.checkExists(any(JobKey.class))).thenReturn(true);
        when(scheduler.checkExists(any(TriggerKey.class))).thenReturn(true);
        when(scheduler.getTriggerState(any(TriggerKey.class))).thenReturn(state);
        when(scheduler.getTrigger(any(TriggerKey.class))).thenReturn(trigger);

        assertThat(admin.status().nextFireTime()).isNull();
    }

    @Test
    @DisplayName("状态查询：没有触发器时 state=NONE、时间为 null")
    void statusWithoutTrigger() throws SchedulerException {
        when(scheduler.checkExists(any(JobKey.class))).thenReturn(true);
        when(scheduler.checkExists(any(TriggerKey.class))).thenReturn(false);

        SettlementJobAdmin.JobStatus status = admin.status();

        assertThat(status.triggerState()).isEqualTo("NONE");
        assertThat(status.nextFireTime()).isNull();
        assertThat(status.previousFireTime()).isNull();
    }

    @Test
    @DisplayName("状态查询：任务本身不存在直接 404")
    void statusRejectsMissingJob() throws SchedulerException {
        when(scheduler.checkExists(any(JobKey.class))).thenReturn(false);

        assertThatThrownBy(() -> admin.status()).isInstanceOf(JobNotRegisteredException.class);
    }

    @Test
    @DisplayName("状态查询的调度器异常翻译")
    void statusFailureWrapped() throws SchedulerException {
        when(scheduler.checkExists(any(JobKey.class))).thenThrow(new SchedulerException("x"));

        assertThatThrownBy(() -> admin.status())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("查询任务状态失败");
    }


    @Test
    @DisplayName("触发器按配置的时区解释 cron，不跟 JVM 默认时区走")
    void triggerCarriesConfiguredZone() throws SchedulerException {
        // JVM 默认时区是 Asia/Shanghai 时，配成 UTC 才能区分"读配置"和"读默认值"
        SettlementJobAdmin utcAdmin = new SettlementJobAdmin(scheduler, properties(true, "UTC"), recorder);
        when(scheduler.checkExists(any(JobKey.class))).thenReturn(false);
        when(scheduler.checkExists(any(TriggerKey.class))).thenReturn(false);

        utcAdmin.ensureRegistered();

        ArgumentCaptor<Trigger> captor = ArgumentCaptor.forClass(Trigger.class);
        verify(scheduler).scheduleJob(captor.capture());
        assertThat(captor.getValue()).isInstanceOf(CronTrigger.class);
        CronTrigger trigger = (CronTrigger) captor.getValue();
        assertThat(trigger.getTimeZone().getID()).isEqualTo("UTC");
        assertThat(trigger.getCronExpression()).isEqualTo("0/2 * * * * ?");
    }

    private static ScheduleProperties properties(boolean autoRegister) {
        return properties(autoRegister, ScheduleProperties.DEFAULT_ZONE);
    }

    private static ScheduleProperties properties(boolean autoRegister, String zone) {
        return new ScheduleProperties(new ScheduleProperties.Settlement(
                "settlementJob", "0/2 * * * * ?", 5, 3, Duration.ZERO, autoRegister, zone));
    }

    @Test
    @DisplayName("多实例同时冷启动：addJob 撞 AlreadyExists 不当作失败，触发器照挂")
    void ensureRegisteredToleratesConcurrentAdd() throws SchedulerException {
        when(scheduler.checkExists(any(JobKey.class))).thenReturn(false);
        when(scheduler.checkExists(any(TriggerKey.class))).thenReturn(false);
        org.mockito.Mockito.doThrow(new ObjectAlreadyExistsException("other instance won"))
                .when(scheduler).addJob(any(), any(Boolean.class));

        admin.ensureRegistered();

        verify(scheduler).scheduleJob(any(Trigger.class));
    }

    @Test
    @DisplayName("多实例同时挂触发器：scheduleJob 撞 AlreadyExists 同样不当作失败")
    void ensureRegisteredToleratesConcurrentSchedule() throws SchedulerException {
        when(scheduler.checkExists(any(JobKey.class))).thenReturn(true);
        when(scheduler.checkExists(any(TriggerKey.class))).thenReturn(false);
        org.mockito.Mockito.doThrow(new ObjectAlreadyExistsException("other instance won"))
                .when(scheduler).scheduleJob(any(Trigger.class));

        admin.ensureRegistered();

        verify(scheduler, never()).rescheduleJob(any(TriggerKey.class), any(Trigger.class));
    }

    @Test
    @DisplayName("改了 cron 重启要生效：库里表达式与配置不同 → rescheduleJob")
    void ensureRegisteredRealignsChangedCron() throws SchedulerException {
        CronTrigger stored = mock(CronTrigger.class);
        when(stored.getCronExpression()).thenReturn("0 0 3 * * ?");
        when(scheduler.checkExists(any(JobKey.class))).thenReturn(true);
        when(scheduler.checkExists(any(TriggerKey.class))).thenReturn(true);
        when(scheduler.getTrigger(any(TriggerKey.class))).thenReturn(stored);

        admin.ensureRegistered();

        ArgumentCaptor<Trigger> captor = ArgumentCaptor.forClass(Trigger.class);
        verify(scheduler).rescheduleJob(any(TriggerKey.class), captor.capture());
        assertThat(((CronTrigger) captor.getValue()).getCronExpression()).isEqualTo("0/2 * * * * ?");
    }

    @Test
    @DisplayName("cron 没变就不动触发器：每次重启都重排会把下一次触发时间推走")
    void ensureRegisteredKeepsUnchangedCron() throws SchedulerException {
        CronTrigger stored = mock(CronTrigger.class);
        when(stored.getCronExpression()).thenReturn("0/2 * * * * ?");
        when(scheduler.checkExists(any(JobKey.class))).thenReturn(true);
        when(scheduler.checkExists(any(TriggerKey.class))).thenReturn(true);
        when(scheduler.getTrigger(any(TriggerKey.class))).thenReturn(stored);

        admin.ensureRegistered();

        verify(scheduler, never()).rescheduleJob(any(TriggerKey.class), any(Trigger.class));
        verify(scheduler, never()).scheduleJob(any(Trigger.class));
    }

    @Test
    @DisplayName("库里同名触发器不是 CronTrigger 时不碰它（可能是别的组件换过实现）")
    void ensureRegisteredSkipsNonCronTrigger() throws SchedulerException {
        when(scheduler.checkExists(any(JobKey.class))).thenReturn(true);
        when(scheduler.checkExists(any(TriggerKey.class))).thenReturn(true);
        when(scheduler.getTrigger(any(TriggerKey.class))).thenReturn(mock(Trigger.class));

        admin.ensureRegistered();

        verify(scheduler, never()).rescheduleJob(any(TriggerKey.class), any(Trigger.class));
    }

    @Test
    @DisplayName("auto-register 关掉时摘掉库里残留的触发器：否则改成 false 重启后旧 cron 照跑")
    void autoRegisterFalseRemovesStaleTrigger() throws SchedulerException {
        admin = new SettlementJobAdmin(scheduler, properties(false), recorder);
        when(scheduler.checkExists(any(JobKey.class))).thenReturn(true);
        when(scheduler.checkExists(any(TriggerKey.class))).thenReturn(true);

        admin.ensureRegistered();

        verify(scheduler).unscheduleJob(any(TriggerKey.class));
        verify(scheduler, never()).scheduleJob(any(Trigger.class));
    }

    @Test
    @DisplayName("任务在但没挂触发器：pause/resume 回 409（未挂 cron），不是 404")
    void pauseAndResumeRejectWhenJobHasNoTrigger() throws SchedulerException {
        when(scheduler.checkExists(any(JobKey.class))).thenReturn(true);
        when(scheduler.checkExists(any(TriggerKey.class))).thenReturn(false);

        assertThatThrownBy(() -> admin.pause())
                .isInstanceOf(JobNotScheduledException.class)
                .hasMessageContaining("settlementJob");
        assertThatThrownBy(() -> admin.resume())
                .isInstanceOf(JobNotScheduledException.class)
                .hasMessageContaining("settlementJob");
        verify(scheduler, never()).pauseTrigger(any(TriggerKey.class));
        verify(scheduler, never()).resumeTrigger(any(TriggerKey.class));
    }
}
