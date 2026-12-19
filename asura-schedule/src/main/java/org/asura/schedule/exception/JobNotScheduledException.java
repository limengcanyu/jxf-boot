package org.asura.schedule.exception;

/**
 * 任务存在，但没有挂 cron 触发器（{@code auto-register=false}，或触发器被人工删掉）。
 * <p>
 * 必须与 {@link JobNotRegisteredException} 分开：那个是"任务真没了"，这个是"任务在、只是没上闹钟"。
 * 混成 404 会让运维以为任务丢了，从而去补注册一个本来就在的任务。
 */
public class JobNotScheduledException extends RuntimeException {

    public JobNotScheduledException(String jobName) {
        super("任务未挂 cron 触发器：" + jobName);
    }
}