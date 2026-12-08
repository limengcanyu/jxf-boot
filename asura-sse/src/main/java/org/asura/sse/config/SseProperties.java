package org.asura.sse.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;

/**
 * SSE 配置。
 * <p>
 * 这几个值都有"出事才知道重要"的属性：心跳间隔大于中间层的读超时，连接会被代理单方面掐断；
 * 超时为 0 表示永不断开，连接数只增不减。
 */
@ConfigurationProperties(prefix = "sse")
public record SseProperties(Duration timeout,
                            Duration heartbeatInterval,
                            int replayBufferSize,
                            List<String> allowedOrigins) {

    public SseProperties {
        if (timeout == null) {
            timeout = Duration.ofMinutes(5);
        }
        if (heartbeatInterval == null) {
            heartbeatInterval = Duration.ofSeconds(15);
        }
        if (replayBufferSize <= 0) {
            replayBufferSize = 100;
        }
        if (allowedOrigins == null || allowedOrigins.isEmpty()) {
            allowedOrigins = List.of("*");
        }
    }
}