package org.asura.webflux.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 流与聚合的参数。
 *
 * @param intervalMillis          采样间隔，决定 SSE 的推送频率
 * @param bufferSize              每个订阅者允许积压的条数，超过按丢弃策略处理
 * @param downstreamTimeoutMillis 聚合下游的超时时间，超过就走降级
 * @param defaultMaxEvents        不传 max 参数时每个流最多推几条，避免 SSE 永不结束
 * @param maxEventsLimit          max 参数的上限
 */
@ConfigurationProperties("asura.webflux")
public record WebfluxProperties(
        @DefaultValue("100") long intervalMillis,
        @DefaultValue("8") int bufferSize,
        @DefaultValue("200") long downstreamTimeoutMillis,
        @DefaultValue("10") int defaultMaxEvents,
        @DefaultValue("100") int maxEventsLimit) {

    /** 超时上限：一小时。再大的值等价于"没有超时"，是配置错误而不是需求。 */
    public static final long MAX_TIMEOUT_MILLIS = 3_600_000L;

    public WebfluxProperties {
        if (intervalMillis <= 0) {
            throw new IllegalArgumentException("asura.webflux.interval-millis 必须为正数，实际 " + intervalMillis);
        }
        if (bufferSize <= 0) {
            throw new IllegalArgumentException("asura.webflux.buffer-size 必须为正数，实际 " + bufferSize);
        }
        if (downstreamTimeoutMillis <= 0 || downstreamTimeoutMillis > MAX_TIMEOUT_MILLIS) {
            throw new IllegalArgumentException("asura.webflux.downstream-timeout-millis 必须在 1~" + MAX_TIMEOUT_MILLIS
                    + " 之间，实际 " + downstreamTimeoutMillis);
        }
        if (defaultMaxEvents <= 0 || maxEventsLimit < defaultMaxEvents) {
            throw new IllegalArgumentException("max-events 配置不合法: default=" + defaultMaxEvents
                    + ", limit=" + maxEventsLimit);
        }
    }
}
