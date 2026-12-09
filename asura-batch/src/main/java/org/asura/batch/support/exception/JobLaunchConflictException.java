package org.asura.batch.support.exception;

import org.springframework.http.HttpStatus;

/**
 * 同一个 job 用同一组参数重复启动：上次已完成（或仍在跑），Spring Batch 拒绝创建新的执行。
 *
 * <p>这不是"参数错了"（400），也不是"服务端故障"（500），而是资源状态冲突，所以是 409。
 */
public class JobLaunchConflictException extends ApiException {

    public JobLaunchConflictException(String jobName, String reason) {
        super(HttpStatus.CONFLICT, "job 无法启动：" + jobName + "，" + reason);
    }
}
