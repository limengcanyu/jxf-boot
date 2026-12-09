package org.asura.batch.service.dto;

/**
 * 启动命令。{@code runId} 是 job 的识别参数：同一 job + 同一 runId 视为"同一次运行"，
 * 上次已完成时再次启动会被 Spring Batch 拒绝（409），这正是幂等的抓手。
 */
public record LaunchCommand(String runId) {

    public LaunchCommand {
        if (runId == null || runId.isBlank()) {
            throw new IllegalArgumentException("runId 不能为空");
        }
        if (!runId.matches("[A-Za-z0-9_-]{1,64}")) {
            throw new IllegalArgumentException("runId 只能是字母、数字、下划线、短横线，长度 1~64");
        }
    }
}
