package org.asura.webflux.web.dto;

/**
 * 流运行时统计。
 *
 * <p>{@code producerAlive} 与 {@code productionFailures} 是"服务健康但不再出数据"的唯一外部信号：
 * 采样循环被异常杀掉时 HTTP 照样 200、actuator 照样 UP，只有这两个字段会变。</p>
 *
 * <p>{@code publishFailures} 是第三种静默：循环还活着、每轮都在跑，但写进去的流已经被终止
 * （{@code FAIL_TERMINATED}），数据一条都到不了订阅者。</p>
 */
public record StreamStatsResponse(
        int activeSubscribers,
        long totalSubscriptions,
        long closedSubscriptions,
        long dropped,
        int bufferSize,
        boolean producerAlive,
        long productionFailures,
        long publishFailures) {
}
