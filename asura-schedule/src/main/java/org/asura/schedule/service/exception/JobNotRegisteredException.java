package org.asura.schedule.service.exception;

/**
 * 定时任务不存在。调度后台里点了一个已被删掉的任务时用这个，而不是抛 500。
 */
public class JobNotRegisteredException extends RuntimeException {

    public JobNotRegisteredException(String jobName) {
        super("任务未注册：" + jobName);
    }
}